import { inject, onUnmounted, ref, shallowRef, watch, type InjectionKey, type Ref } from 'vue'
import type { RouteMeta } from 'vue-router'
import { ApiError, type SessionDetails } from '../app/api'
import type { useSessionRead } from '../app/session'

declare module 'vue-router' {
  interface RouteMeta {
    /** 后台页面的面包屑标题和所属分组；站点分组对管理员显示为「站点」。 */
    workspace?: { title: string; group: 'workspace' | 'settings' | 'site' }
  }
}

export interface WorkspaceContext {
  /** 外壳读取的当前会话；换号、退出或回到前台时由外壳重新读取，页面不各自再请求。 */
  session: ReturnType<typeof useSessionRead<SessionDetails>>
  /** 是否为发布管理员，由布局配置和数据管理页在加载后回填，顶栏据此显示「查看访客页」。 */
  canPublish: Ref<boolean>
}

export const workspaceKey: InjectionKey<WorkspaceContext> = Symbol('workspace')

/** 只能在 WorkspaceShell 的子页面里调用。 */
export function injectWorkspace() {
  const context = inject(workspaceKey)
  if (!context) throw new Error('该页面必须渲染在后台外壳内。')
  return context
}

/**
 * 站点管理类页面（组件库、站点管理）的数据读取：等后台外壳确认当前账号后再请求，不各自再读一次会话。
 * 外壳重新确认会话时先清空页面数据，不把上一账号的管理数据留在屏幕上；非管理员不发管理请求，直接按 403 展示。
 */
export function useAdminRead<T>(load: (viewer: SessionDetails, signal: AbortSignal) => Promise<T>) {
  const { session: { value: viewer } } = injectWorkspace()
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
    const current = viewer.value
    if (!current) return
    const request = new AbortController()
    active = request
    try {
      if (!current.canManageSite) throw new ApiError(403, null, 'FORBIDDEN')
      const result = await load(current, request.signal)
      if (!request.signal.aborted) value.value = result
    } catch (failure) {
      if (!request.signal.aborted) error.value = failure
    } finally {
      if (!request.signal.aborted) pending.value = false
    }
  }

  watch(viewer, (current) => { if (current) void refresh(); else clear() }, { immediate: true, flush: 'sync' })
  onUnmounted(clear)
  return { value, error, pending, refresh, clear }
}
