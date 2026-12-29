import { onMounted, onUnmounted, readonly, shallowRef } from 'vue'
import type { GridPosition, GridRect } from '../app/api'
import { COLUMNS } from '../station/grid'
import { inBounds, placementProblem } from './geometry'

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
}

export function useLayoutDrag(grid: () => HTMLElement | undefined, viewport: () => HTMLElement | undefined,
                              positions: () => readonly GridPosition[], maxRows: () => number,
                              feedback: (notice: string) => void, scale: () => number = () => 1) {
  const ghost = shallowRef<{ rect: GridRect; valid: boolean }>()
  // 最近一次按在把手上的指针手势是否移动到了拖动距离；组件库把手据此区分「点按添加」和拖动结束后浏览器补发的 click。
  const dragged = shallowRef(false)
  // 正在移动或缩放的已有卡片；指针越过拖动距离后记下，结束时清空。只用于让画布把这张卡变淡，落点仍由虚影表示。
  const held = shallowRef<string>()
  let active: ActiveDrag | undefined
  let candidate: GridRect | undefined
  let moved = false
  let issue = ''

  function start(event: PointerEvent, source: DragSource) {
    if (active) return
    dragged.value = false
    const bounds = grid()?.getBoundingClientRect()
    if (!bounds || event.button !== 0 || !event.isPrimary || event.pointerType === 'touch') return
    const target = event.currentTarget as HTMLElement
    active = { ...source, id: event.pointerId, originX: event.clientX, originY: event.clientY,
      gridLeft: bounds.left, gridTop: bounds.top, target }
    target.setPointerCapture(event.pointerId)
    event.preventDefault()
  }

  function update(event: PointerEvent) {
    const current = active
    const el = grid(), scroll = viewport()
    if (!current || current.id !== event.pointerId || !el || !scroll) return
    const { clientX: x, clientY: y } = event
    if (!moved && Math.hypot(x - current.originX, y - current.originY) < 5) return
    moved = true
    held.value = current.currentId
    const bounds = el.getBoundingClientRect(), clip = scroll.getBoundingClientRect(), css = getComputedStyle(el)
    const inside = x >= Math.max(bounds.left, clip.left) && x < Math.min(bounds.right, clip.right)
      && y >= Math.max(bounds.top, clip.top) && y < Math.min(bounds.bottom, clip.bottom)
    if (!inside) {
      candidate = undefined
      ghost.value = undefined
      issue = '请把卡片拖到画布内。'
      return
    }
    const gap = parseFloat(css.columnGap), s = scale()
    // 画布内容被整体缩小显示：包围盒和指针位移都是屏幕像素，先除以缩放系数换算回虚拟坐标，
    // 再根据真正渲染的网格反推步长；滚动容器移动后仍保留拖动起点和手柄偏移。
    const stepX = (bounds.width / s + gap) / COLUMNS
    // 行高是随画布宽度变化的算式，读不出数值；取已排版的首行高度。排版值不受 transform 缩放影响，无需换算。
    const stepY = parseFloat(css.gridTemplateRows) + parseFloat(css.rowGap)
    const dx = Math.round(((x - current.originX) + (current.gridLeft - bounds.left)) / (s * stepX))
    const dy = Math.round(((y - current.originY) + (current.gridTop - bounds.top)) / (s * stepY))
    const rect = current.rect
    candidate = current.kind === 'add'
      ? { ...rect, x: Math.floor((x - bounds.left) / (s * stepX)), y: Math.floor((y - bounds.top) / (s * stepY)) }
      : current.kind === 'move' ? { ...rect, x: rect.x + dx, y: rect.y + dy }
        : { ...rect, w: rect.w + dx, h: rect.h + dy }
    issue = placementProblem(candidate, current.minimum, positions(), current.currentId, maxRows())
    ghost.value = inBounds(candidate, maxRows()) ? { rect: candidate, valid: !issue } : undefined
  }

  function cancel() {
    if (active?.target.hasPointerCapture(active.id)) active.target.releasePointerCapture(active.id)
    dragged.value = moved
    held.value = undefined
    active = undefined
    candidate = undefined
    ghost.value = undefined
    moved = false
    issue = ''
  }

  function end(event: PointerEvent) {
    const current = active
    if (!current || current.id !== event.pointerId) return
    update(event)
    const result = moved && !issue ? candidate : undefined
    const failed = moved ? issue : ''
    cancel()
    if (result) current.drop(result)
    else if (failed) feedback(failed)
  }

  function pointerCancel(event: PointerEvent) { if (active?.id === event.pointerId) cancel() }
  function keyboard(event: KeyboardEvent) { if (event.key === 'Escape' && active) cancel() }

  onMounted(() => {
    window.addEventListener('pointermove', update)
    window.addEventListener('pointerup', end)
    window.addEventListener('pointercancel', pointerCancel)
    window.addEventListener('keydown', keyboard)
  })
  onUnmounted(() => {
    cancel()
    window.removeEventListener('pointermove', update)
    window.removeEventListener('pointerup', end)
    window.removeEventListener('pointercancel', pointerCancel)
    window.removeEventListener('keydown', keyboard)
  })

  return { start, cancel, ghost, dragged: readonly(dragged), held: readonly(held) }
}
