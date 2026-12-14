<script lang="ts">
// Chromium 会在按钮被禁用的瞬间让它失焦。有的弹窗要先等请求再打开（例如读取卡片详情后才进入编辑），
// 挂载时 document.activeElement 已经是 body，认不出触发按钮；这里记下最近因禁用而失焦的元素，供挂载时找回。
let disabledTrigger: { element: HTMLElement; at: number } | undefined
function trackDisabledTrigger(event: FocusEvent) {
  const target = event.target
  if (target instanceof HTMLElement && target.matches(':disabled')) disabledTrigger = { element: target, at: Date.now() }
}
if (typeof document !== 'undefined') document.addEventListener('focusout', trackDisabledTrigger, true)
</script>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, useId } from 'vue'

const props = defineProps<{ title: string; description?: string; locked?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const dialog = ref<HTMLDialogElement>()
const titleId = useId()
const descriptionId = useId()
// 模板引用在卸载过程中会被置空，这里另存弹窗元素，卸载时仍可判断和关闭它。
let element: HTMLDialogElement | undefined
let unmounting = false
let opener: HTMLElement | null = null
let retry: ReturnType<typeof setTimeout> | undefined
let initialRetry: ReturnType<typeof setTimeout> | undefined

onMounted(() => {
  // 记录触发元素，关闭后把焦点还回去；触发元素已被重新渲染掉时不再强行移动焦点。
  // 当前焦点在 body 上时（触发按钮因禁用而失焦），用 5 秒内因此失焦且仍在页面里的那个元素。
  const active = document.activeElement instanceof HTMLElement ? document.activeElement : null
  const recent = disabledTrigger && Date.now() - disabledTrigger.at < 5000 && disabledTrigger.element.isConnected
    ? disabledTrigger.element : null
  opener = active && active !== document.body ? active : recent ?? active
  element = dialog.value
  element?.showModal()
  // 浏览器对脚本插入的弹窗里的 autofocus 处理不一致（有的只把焦点放在弹窗本身），打开后在这里统一决定。
  focusInitial(element, 15)
})

/** 初始焦点：优先 autofocus 的控件，否则是第一个可操作控件。 */
function initialFocus(element?: HTMLDialogElement) {
  if (!element) return
  const marked = element.querySelector<HTMLElement>('[autofocus]')
  if (marked && !marked.matches(':disabled')) return marked
  return [...element.querySelectorAll<HTMLElement>('a[href], button, input:not([type="hidden"]), select, textarea, [tabindex]:not([tabindex="-1"])')]
    .find(control => !control.matches(':disabled'))
}

/**
 * 弹窗可能在请求收尾前挂载（例如读取卡片详情后才进入编辑），那一刻控件还是禁用的，
 * 所以每 100 毫秒再看一次。用户已经自己把焦点移到弹窗里的其他控件时不再改动。
 */
function focusInitial(element: HTMLDialogElement | undefined, attempts: number) {
  clearTimeout(initialRetry)
  const target = initialFocus(element)
  if (!target) {
    if (element?.open && attempts > 0) initialRetry = setTimeout(() => focusInitial(element, attempts - 1), 100)
    return
  }
  const current = document.activeElement
  if (current && current !== element && element?.contains(current)) return
  target.focus({ preventScroll: true })
}

function restoreFocus() {
  clearTimeout(retry)
  // 触发按钮在弹窗打开期间多半是禁用的，列表重新读取后才恢复；其间每 100 毫秒重试一次。
  // 用户已自行把焦点移到别处，或按钮随旧列表一起被移除时，改为落到页面主区域，不停留在地址栏。
  const fallback = document.querySelector<HTMLElement>('#main-content')
  let attempts = 25
  const attempt = () => {
    const current = document.activeElement
    // Chromium 先派发 close 事件，之后才把焦点移出弹窗。焦点还在弹窗里说明尚未移走，等一等再看。
    if (current && current !== document.body && element?.contains(current)) {
      if (attempts-- > 0) retry = setTimeout(attempt, 100)
      return
    }
    // 用户已自行把焦点移到别处时不再改动。
    if (current !== document.body && current !== opener) return
    const target = opener?.isConnected ? opener : fallback
    if (!target) return
    // 浏览器已把焦点还给触发元素。它可能随后才被禁用（例如还原草稿之后），稍后再确认一次。
    if (current === opener) {
      if (attempts-- > 0) retry = setTimeout(settled, 100)
      return
    }
    if (target.matches(':disabled')) {
      // 触发按钮在操作后可能一直不可用（例如还原草稿之后），等不到就落到页面主区域。
      if (attempts-- > 0) retry = setTimeout(attempt, 100)
      else fallback?.focus({ preventScroll: true })
      return
    }
    target.focus({ preventScroll: true })
  }
  /** 触发元素仍持有焦点就结束；焦点已丢失（例如它被禁用或移除）时回到一般的回焦流程。 */
  const settled = () => { if (opener && document.activeElement !== opener) attempt() }
  attempt()
}

/** 统一的关闭入口：取消按钮、保存成功和 Esc 都从这里收口。 */
function close() {
  clearTimeout(initialRetry)
  dialog.value?.close()
  // close 事件是异步派发的；父级若随即移除本组件就收不到事件，所以在这里先回焦。
  restoreFocus()
}

function cancel(event: Event) {
  // Esc 不直接关：先拦截再走 close()，避免绕过回焦逻辑；请求进行中不允许关闭。
  event.preventDefault()
  if (props.locked) return
  close()
}

function closed() {
  restoreFocus()
  // 父级已经移除本组件时不再通知：它的状态早已更新，再触发取消类处理反而可能撤销刚完成的操作。
  if (!unmounting) emit('close')
}

onBeforeUnmount(() => {
  clearTimeout(initialRetry)
  // 弹窗仍打开时被父级移除（确认后执行、保存成功、页面自己的「取消」）。弹窗开着时页面其余部分
  // 不能获得焦点，所以先把它关掉再补做回焦。浏览器此时不会再派发 close 事件，但 close() 会入队一个。
  if (element?.open) {
    unmounting = true
    element.close()
    restoreFocus()
  }
})

defineExpose({ close })
</script>

<template>
  <dialog ref="dialog" class="dialog" :aria-labelledby="titleId" :aria-describedby="description ? descriptionId : undefined"
    @cancel="cancel" @close="closed">
    <h2 :id="titleId">{{ title }}</h2>
    <p v-if="description" :id="descriptionId">{{ description }}</p>
    <div class="dialog-body"><slot /></div>
    <div v-if="$slots.actions" class="dialog-actions"><slot name="actions" /></div>
  </dialog>
</template>
