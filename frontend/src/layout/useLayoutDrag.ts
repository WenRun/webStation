import { onMounted, onUnmounted, readonly, shallowRef } from 'vue'
import type { GridPosition, GridRect } from '../app/api'
import { COLUMNS } from '../station/grid'
import { inBounds, placementProblem } from './geometry'
import { snapDragRect } from './dragGeometry'

interface DragSource {
  kind: 'add' | 'move' | 'resize'
  rect: GridRect
  minimum: { w: number; h: number }
  currentId?: string
  drop: (rect: GridRect) => void
}

interface ActiveDrag extends DragSource {
  id: number
  originX: number
  originY: number
  gridLeft: number
  gridTop: number
  target: HTMLElement
  sourceBounds?: DOMRect
}

interface Measurements {
  bounds: DOMRect
  clip: DOMRect
  scale: number
  gapX: number
  gapY: number
  stepX: number
  stepY: number
}

const EDGE = 38
const SCROLL_SPEED = 12
const DRAG_DISTANCE = 5

export function useLayoutDrag(grid: () => HTMLElement | undefined, viewport: () => HTMLElement | undefined,
                              positions: () => readonly GridPosition[], maxRows: () => number,
                              feedback: (notice: string) => void, scale: () => number = () => 1) {
  const ghost = shallowRef<{ rect: GridRect; valid: boolean }>()
  const dragged = shallowRef(false)
  const held = shallowRef<string>()
  let active: ActiveDrag | undefined
  let candidate: GridRect | undefined
  let measurement: Measurements | undefined
  let pointer: { x: number; y: number } | undefined
  let frame = 0
  let moved = false
  let issue = ''
  let floating: HTMLElement | undefined
  let floatWidth = 0
  let floatHeight = 0
  let floatX = 0
  let floatY = 0
  let settling: Animation | undefined
  let settlingElement: HTMLElement | undefined
  let lastScrollFrame = 0

  function measure(): Measurements | undefined {
    const el = grid(), scroll = viewport()
    if (!el || !scroll) return
    const bounds = el.getBoundingClientRect(), rawClip = scroll.getBoundingClientRect(), css = getComputedStyle(el)
    // 滚动容器可能延伸到浏览器视口之外，边缘滚动以真正可见的区域为准。
    const clip = new DOMRect(Math.max(0, rawClip.left), Math.max(0, rawClip.top),
      Math.max(0, Math.min(window.innerWidth, rawClip.right) - Math.max(0, rawClip.left)),
      Math.max(0, Math.min(window.innerHeight, rawClip.bottom) - Math.max(0, rawClip.top)))
    const s = scale(), gapX = parseFloat(css.columnGap) || 0, gapY = parseFloat(css.rowGap) || 0
    const stepX = (bounds.width / s + gapX) / COLUMNS
    const stepY = parseFloat(css.gridTemplateRows) + gapY
    if (!(s > 0 && stepX > 0 && stepY > 0)) return
    return { bounds, clip, scale: s, gapX, gapY, stepX, stepY }
  }

  function clearSettling() {
    settling?.cancel()
    settlingElement?.remove()
    settling = undefined
    settlingElement = undefined
  }

  function start(event: PointerEvent, source: DragSource) {
    if (active) return
    dragged.value = false
    if (event.button !== 0 || !event.isPrimary) return
    measurement = measure()
    if (!measurement) return
    clearSettling()
    const target = event.currentTarget as HTMLElement
    const sourceElement = source.currentId
      ? grid()?.querySelector<HTMLElement>(`[data-card-id="${CSS.escape(source.currentId)}"]`) : undefined
    active = { ...source, id: event.pointerId, originX: event.clientX, originY: event.clientY,
      gridLeft: measurement.bounds.left, gridTop: measurement.bounds.top, target,
      sourceBounds: sourceElement?.getBoundingClientRect() }
    target.setPointerCapture(event.pointerId)
    event.preventDefault()
  }

  function createFloating(current: ActiveDrag, m: Measurements) {
    if (floating) return
    const source = current.sourceBounds
    const el = document.createElement('div')
    el.className = 'layout-drag-float'
    el.setAttribute('aria-hidden', 'true')
    el.inert = true
    const tile = current.currentId
      ? grid()?.querySelector<HTMLElement>(`[data-card-id="${CSS.escape(current.currentId)}"] .tile`) : undefined
    if (current.kind === 'resize') {
      el.classList.add('layout-drag-resize')
    } else if (tile) {
      const copy = tile.cloneNode(true) as HTMLElement
      copy.classList.remove('held', 'selected')
      copy.querySelectorAll('[id]').forEach(node => node.removeAttribute('id'))
      copy.removeAttribute('id')
      // 浮层移到 body 后脱离画布选择器，保留卡片实际内边距。
      const css = getComputedStyle(tile)
      copy.style.padding = css.padding
      el.append(copy)
    } else {
      el.classList.add('layout-drag-label')
      const icon = current.target.querySelector('.ico')?.cloneNode(true)
      if (icon) el.append(icon)
      const label = document.createElement('span')
      label.textContent = current.target.closest('.lib-row, .template-choice')?.querySelector('strong')?.textContent ?? '组件'
      el.append(label)
    }
    floatWidth = source ? source.width : (current.rect.w * m.stepX - m.gapX) * m.scale
    floatHeight = source ? source.height : (current.rect.h * m.stepY - m.gapY) * m.scale
    // 浮层使用屏幕像素，画布缩放已经包含在测量结果里。
    floatX = source ? current.originX - source.left : Math.min(28, floatWidth / 2)
    floatY = source ? current.originY - source.top : Math.min(20, floatHeight / 2)
    if (current.kind === 'resize' && source) { floatX = source.width; floatY = source.height }
    el.style.width = `${floatWidth}px`
    el.style.height = `${floatHeight}px`
    document.body.append(el)
    floating = el
  }

  function render(x: number, y: number) {
    const current = active
    if (!current) return
    if (!moved && Math.hypot(x - current.originX, y - current.originY) < DRAG_DISTANCE) return
    if (!measurement) measurement = measure()
    const m = measurement
    if (!m) return
    moved = true
    held.value = current.currentId
    createFloating(current, m)
    const { bounds, clip, scale: s } = m
    const inside = x >= Math.max(bounds.left, clip.left) && x < Math.min(bounds.right, clip.right)
      && y >= Math.max(bounds.top, clip.top) && y < Math.min(bounds.bottom, clip.bottom)
    if (floating) {
      if (current.kind === 'resize' && current.sourceBounds) {
        const width = Math.max(1, current.sourceBounds.width + x - current.originX + current.gridLeft - bounds.left)
        const height = Math.max(1, current.sourceBounds.height + y - current.originY + current.gridTop - bounds.top)
        floating.style.transform = `translate3d(${bounds.left + current.rect.x * m.stepX * s}px,${bounds.top + current.rect.y * m.stepY * s}px,0) scale(${width / floatWidth},${height / floatHeight})`
      } else {
        floating.style.transform = `translate3d(${x - floatX}px,${y - floatY}px,0)`
      }
      floating.classList.toggle('outside', !inside)
    }
    if (!inside) {
      candidate = undefined
      ghost.value = undefined
      issue = '请把卡片拖到画布内。'
      return
    }
    const next = snapDragRect(current.kind, current.rect,
      { x: current.originX, y: current.originY, gridLeft: current.gridLeft, gridTop: current.gridTop }, { x, y }, m)
    // 指针仍在同一格时复用校验结果，避免每个像素都扫描全部卡片。
    if (candidate && next.x === candidate.x && next.y === candidate.y && next.w === candidate.w && next.h === candidate.h) return
    candidate = next
    issue = placementProblem(next, current.minimum, positions(), current.currentId, maxRows())
    ghost.value = inBounds(next, maxRows()) ? { rect: next, valid: !issue } : undefined
  }

  function schedule() {
    if (!frame && active) frame = requestAnimationFrame(tick)
  }

  function tick(time: number) {
    frame = 0
    if (!active || !pointer) return
    render(pointer.x, pointer.y)
    const scroll = viewport(), m = measurement
    if (!moved || !scroll || !m) return
    const { clip } = m
    // 只在画布可视区边缘滚动，速度随接近边缘的程度增加。
    const elapsed = lastScrollFrame ? Math.min(32, time - lastScrollFrame) : 16.7
    lastScrollFrame = time
    const speed = (distance: number) => distance < EDGE ? Math.max(1, SCROLL_SPEED * (1 - distance / EDGE) * elapsed / 16.7) : 0
    const { x, y } = pointer
    if (x < clip.left || x > clip.right || y < clip.top || y > clip.bottom) return
    const sx = x - clip.left < EDGE ? -speed(x - clip.left) : clip.right - x < EDGE ? speed(clip.right - x) : 0
    const sy = y - clip.top < EDGE ? -speed(y - clip.top) : clip.bottom - y < EDGE ? speed(clip.bottom - y) : 0
    const beforeX = scroll.scrollLeft, beforeY = scroll.scrollTop
    if (sx || sy) scroll.scrollBy(sx, sy)
    // 桌面画布可能由页面滚动；内部滚动到边界后继续滚动页面。
    if (sy && scroll.scrollTop === beforeY && scroll.scrollHeight <= scroll.clientHeight + beforeY + 1
      && scroll.scrollTop <= beforeY && ((sy > 0 && clip.bottom >= window.innerHeight - 1) || (sy < 0 && clip.top <= 1))) {
      window.scrollBy(0, sy)
    }
    if (scroll.scrollLeft !== beforeX || scroll.scrollTop !== beforeY) {
      measurement = undefined
      schedule()
    }
  }

  function update(event: PointerEvent) {
    if (active?.id !== event.pointerId) return
    pointer = { x: event.clientX, y: event.clientY }
    schedule()
  }

  function invalidate() {
    if (!active) return
    measurement = undefined
    // 滚动可能发生在指针静止时，仍须重新计算吸附位置。
    schedule()
  }

  function cleanup(keepFloat = false) {
    if (frame) cancelAnimationFrame(frame)
    frame = 0
    if (active?.target.hasPointerCapture(active.id)) active.target.releasePointerCapture(active.id)
    dragged.value = moved
    held.value = undefined
    active = undefined
    candidate = undefined
    ghost.value = undefined
    pointer = undefined
    measurement = undefined
    moved = false
    lastScrollFrame = 0
    issue = ''
    if (!keepFloat) floating?.remove()
    floating = undefined
  }

  function cancel() { cleanup() }

  function end(event: PointerEvent) {
    const current = active
    if (!current || current.id !== event.pointerId) return
    render(event.clientX, event.clientY)
    const result = moved && !issue ? candidate : undefined
    const failed = moved ? issue : ''
    const proxy = floating
    const m = measurement
    // 松手可能早于 Vue 更新虚影 DOM，直接从最终吸附坐标计算目标。
    const destination = result && m ? new DOMRect(m.bounds.left + result.x * m.stepX * m.scale,
      m.bounds.top + result.y * m.stepY * m.scale, (result.w * m.stepX - m.gapX) * m.scale,
      (result.h * m.stepY - m.gapY) * m.scale) : undefined
    const back = current.sourceBounds
    const target = destination ?? back
    const animate = proxy && target && !window.matchMedia('(prefers-reduced-motion: reduce)').matches
      && current.kind !== 'resize'
    const from = proxy?.getBoundingClientRect()
    cleanup(!!animate)
    if (result) current.drop(result)
    else if (failed) feedback(failed)
    if (animate && proxy && target && from) {
      settlingElement = proxy
      // 落位期间真实卡片已更新，浮层仅负责短暂的视觉过渡。
      const endTransform = `translate3d(${target.left}px,${target.top}px,0) scale(${target.width / from.width},${target.height / from.height})`
      const startTransform = proxy.style.transform
      settling = proxy.animate([{ transform: startTransform }, { transform: endTransform }],
        { duration: 120, easing: 'ease-out', fill: 'forwards' })
      void settling.finished.catch(() => {}).finally(() => {
        proxy.remove()
        if (settlingElement === proxy) { settlingElement = undefined; settling = undefined }
      })
    }
  }

  function pointerCancel(event: PointerEvent) { if (active?.id === event.pointerId) cancel() }
  function keyboard(event: KeyboardEvent) { if (event.key === 'Escape' && active) cancel() }

  onMounted(() => {
    window.addEventListener('pointermove', update)
    window.addEventListener('pointerup', end)
    window.addEventListener('pointercancel', pointerCancel)
    window.addEventListener('keydown', keyboard)
    window.addEventListener('resize', invalidate)
    window.addEventListener('scroll', invalidate, true)
  })
  onUnmounted(() => {
    cancel()
    clearSettling()
    window.removeEventListener('pointermove', update)
    window.removeEventListener('pointerup', end)
    window.removeEventListener('pointercancel', pointerCancel)
    window.removeEventListener('keydown', keyboard)
    window.removeEventListener('resize', invalidate)
    window.removeEventListener('scroll', invalidate, true)
  })

  return { start, cancel, ghost, dragged: readonly(dragged), held: readonly(held) }
}
