<script setup lang="ts">
import { computed, onUnmounted, provide, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, loadSession } from '../app/api'
import SiteBrand from '../app/SiteBrand.vue'
import StationIcon from '../app/StationIcon.vue'
import { useSessionRead } from '../app/session'
import StationAvatar from '../station/StationAvatar.vue'
import { workspaceKey } from './context'
import '../styles/workspace.css'

const route = useRoute()
const router = useRouter()
// 后台外壳统一读取会话：侧栏按身份显示分组，会话失效时跳转登录；各页面通过 injectWorkspace 复用这份结果。
const checking = ref(false)
const checkFailed = ref(false)
let probe: AbortController | undefined
const session = useSessionRead(loadSession, { onForeground: () => { void confirmSession() } })
const viewer = session.value
provide(workspaceKey, { session })

/** 回到前台只核对身份，避免同一账号的管理表单被重新加载。身份变化时仍清除旧会话数据。 */
async function confirmSession() {
  const previous = viewer.value
  if (!previous) { void session.refresh(); return }
  probe?.abort()
  const request = new AbortController()
  probe = request
  checking.value = true
  checkFailed.value = false
  try {
    const current = await loadSession(request.signal)
    if (request.signal.aborted) return
    if (current.username !== previous.username || current.canManageSite !== previous.canManageSite) {
      await session.refresh()
    }
  } catch (failure) {
    if (!request.signal.aborted && failure instanceof ApiError && failure.status === 401) {
      await session.refresh()
      return
    }
    // 无法确认时暂时遮住后台，保留内存中的输入供重新核对。
    if (!request.signal.aborted) checkFailed.value = true
  } finally {
    if (probe === request) checking.value = false
  }
}
watch(viewer, () => {
  probe?.abort()
  probe = undefined
  checking.value = checkFailed.value = false
}, { flush: 'sync' })
onUnmounted(() => { probe?.abort() })

watch(session.error, (failure) => {
  if (failure instanceof ApiError && failure.status === 401) void router.replace('/login')
})
const admin = computed(() => viewer.value?.canManageSite === true)
const title = computed(() => route.meta.workspace?.title ?? '')
const area = computed(() => admin.value && route.meta.workspace?.group === 'site' ? '站点' : '个人工作区')
const showGuestPage = computed(() => admin.value && route.name === 'guest-layout')
const failed = computed(() => session.error.value !== undefined && !(session.error.value instanceof ApiError && session.error.value.status === 401))
</script>

<template>
  <div v-if="checking || checkFailed" class="page-state" role="status">
    {{ checking ? '正在核对登录状态…' : '暂时无法确认登录状态。' }}
    <button v-if="checkFailed" class="button" type="button" @click="confirmSession">重新核对</button>
  </div>
  <main v-show="!checking && !checkFailed" id="main-content" tabindex="-1" class="admin-screen" aria-label="个人管理后台">
    <aside class="admin-sidebar" aria-label="后台导航">
      <SiteBrand :name="viewer?.siteName ?? 'webStation'" :logo-url="viewer?.siteLogoUrl" />
      <template v-if="viewer">
        <div class="work-badge">
          <StationAvatar :username="viewer.username" :src="viewer.avatarUrl" />
          <div><strong>个人工作区</strong><small>{{ viewer.username }}</small></div>
        </div>
        <p class="side-caption">工作区</p>
        <nav class="side-nav" aria-label="工作区">
          <RouterLink :to="{ name: 'layout' }"><StationIcon name="grid" />布局配置</RouterLink>
          <RouterLink :to="{ name: 'cards' }"><StationIcon name="list" />数据管理</RouterLink>
        </nav>
        <p class="side-caption">设置</p>
        <nav class="side-nav settings-nav" aria-label="工作区设置">
          <RouterLink :to="{ name: 'backup' }"><StationIcon name="external" />导入与导出</RouterLink>
          <RouterLink :to="{ name: 'account' }"><StationIcon name="user" />账号设置</RouterLink>
        </nav>
        <template v-if="admin">
          <p class="side-caption">站点</p>
          <nav class="side-nav" aria-label="站点设置">
            <RouterLink :to="{ name: 'guest-layout' }"><StationIcon name="monitor" />访客工作区</RouterLink>
            <RouterLink :to="{ name: 'plugins' }"><StationIcon name="grid" />组件库</RouterLink>
            <RouterLink :to="{ name: 'admin' }"><StationIcon name="shield" />站点管理</RouterLink>
          </nav>
        </template>
      </template>
      <p v-else-if="failed" class="side-state" role="alert">
        暂时无法确认登录状态。
        <button class="text-button" type="button" @click="session.refresh">重试</button>
      </p>
      <div class="side-bottom">
        <RouterLink to="/"><StationIcon name="back" />返回导航首页</RouterLink>
      </div>
    </aside>
    <section class="admin-main">
      <header class="admin-bar">
        <div class="crumb" aria-label="当前位置"><span>{{ area }}</span><span aria-hidden="true">/</span><strong>{{ title }}</strong></div>
        <div class="inline admin-bar-actions">
          <a v-if="showGuestPage" class="button subtle" href="/?view=public" target="_blank" rel="noopener">查看访客页</a>
          <RouterLink class="button subtle" to="/"><StationIcon name="monitor" />查看导航</RouterLink>
        </div>
      </header>
      <!-- 两个画布复用组件但必须重建实例，避免切换菜单时串用草稿、快照或保存地址。 -->
      <div class="admin-content"><RouterView :key="String(route.name)" /></div>
    </section>
  </main>
</template>
