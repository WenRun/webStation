import { onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { logout } from './api'

const revision = ref(0)
const hidden = ref(0)
const foreground = ref(0)
const channel = typeof window !== 'undefined' && typeof BroadcastChannel !== 'undefined'
  ? new BroadcastChannel('webstation-session') : undefined

if (typeof window !== 'undefined') {
  // 页面缓存可能恢复旧 DOM；离开时清理，返回或恢复前台时重新向服务端确认。
  window.addEventListener('pagehide', () => { hidden.value++ })
  window.addEventListener('pageshow', (event) => { if (event.persisted) revision.value++ })
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') foreground.value++
  })
  channel?.addEventListener('message', (event) => {
    if (event.data === 'session-changed') revision.value++
  })
}

export function announceSessionChange(refreshCurrent = true) {
  if (refreshCurrent) revision.value++
  // 跨页只发送失效通知，不传身份、令牌或私有数据。
  channel?.postMessage('session-changed')
}

export function useSessionRead<T>(load: (signal: AbortSignal) => Promise<T>, options: {
  onInvalidate?: () => void; onForeground?: () => void
} = {}) {
  const value = shallowRef<T>()
  const error = shallowRef<unknown>()
  const pending = ref(true)
  let active: AbortController | undefined

  function clear() {
    active?.abort()
    value.value = undefined
    error.value = undefined
    pending.value = true
  }

  async function refresh() {
    clear()
    const request = new AbortController()
    active = request
    try {
      const result = await load(request.signal)
      if (!request.signal.aborted) value.value = result
    } catch (failure) {
      if (!request.signal.aborted) error.value = failure
    } finally {
      if (!request.signal.aborted) pending.value = false
    }
  }

  onMounted(refresh)
  onUnmounted(clear)
  // 调用方可在会话重验前丢弃关联输入；常规分页或重试不属于换会话。
  function invalidate() { options.onInvalidate?.(); void refresh() }
  watch(revision, invalidate, { flush: 'sync' })
  // 有未保存画布时，回到前台先核对身份而非丢弃同账号草稿；退出/换号仍立即清空。
  watch(foreground, () => options.onForeground ? options.onForeground() : invalidate(), { flush: 'sync' })
  watch(hidden, () => { options.onInvalidate?.(); clear() }, { flush: 'sync' })
  return { value, error, pending, refresh, clear }
}

export function useSignOut(onSignedOut: () => void | Promise<unknown>) {
  const signingOut = ref(false)
  const signOutFailed = ref(false)
  let active: AbortController | undefined

  async function signOut() {
    if (signingOut.value) return
    signingOut.value = true
    signOutFailed.value = false
    const request = new AbortController()
    active = request
    try {
      await logout(request.signal)
      // 即使发起退出的页面已离开，也通知同源页面重新校验会话。
      if (request.signal.aborted) announceSessionChange()
      else await onSignedOut()
    } catch {
      if (!request.signal.aborted) signOutFailed.value = true
    } finally {
      signingOut.value = false
    }
  }

  onUnmounted(() => active?.abort())
  return { signingOut, signOutFailed, signOut }
}
