<script setup lang="ts">
import { computed, onUnmounted, ref, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import {
  ApiError, changeManagedAccountStatus, loadAdminAudit, loadAdminSite, loadManagedAccounts,
  loadSession, revokeManagedAccountSessions, saveAdminSite,
} from '../app/api'
import type { ManagedAccount } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const search = ref('')
const query = ref('')
const userPage = ref(1)
const auditPage = ref(1)
const registrationOpen = ref(false)
const lanOrigins = ref('')
const busy = ref(false)
const formError = ref('')
const notice = ref<{ username: string; text: string }>()
const confirmation = ref<{ user: ManagedAccount; kind: 'status' | 'revoke' }>()
let mutation: AbortController | undefined

const { value: state, error, pending, refresh, clear } = useSessionRead(async (signal) => {
  const viewer = await loadSession(signal)
  if (!viewer.canManageSite) throw new ApiError(403, null, 'FORBIDDEN')
  const [site, users, audit] = await Promise.all([
    loadAdminSite(signal), loadManagedAccounts(query.value, userPage.value, signal), loadAdminAudit(auditPage.value, signal),
  ])
  return { viewer, site, users, audit }
})
const statusDescription = computed(() => confirmation.value?.kind === 'revoke' ? '撤销会话'
  : confirmation.value?.user.status === 'ACTIVE' ? '停用账号' : '恢复账号')
const accessDenied = computed(() => error.value instanceof ApiError && error.value.status === 403)
const readUnauthorized = computed(() => error.value instanceof ApiError && error.value.status === 401)
const auditActions: Record<string, string> = {
  REGISTRATION_UPDATE: '更新开放注册', LAN_ORIGINS_UPDATE: '更新内网入口',
  ACCOUNT_STATUS_UPDATE: '修改账号状态', SESSIONS_REVOKE: '撤销会话',
  PLUGIN_DEFAULTS_UPDATE: '修改组件默认值', PLUGIN_DELIST: '下架组件', PLUGIN_RELIST: '重新上架组件',
}
const formatDate = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })

function dateLabel(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : formatDate.format(date)
}

watchEffect(() => { document.title = `站点管理 · ${state.value?.viewer?.siteName ?? 'webStation'}` })
watch(state, (snapshot) => {
  mutation?.abort()
  mutation = undefined
  busy.value = false
  registrationOpen.value = snapshot?.site.registrationOpen ?? false
  lanOrigins.value = snapshot?.site.lanOrigins.join('\n') ?? ''
  confirmation.value = undefined
  formError.value = ''
  if (snapshot && notice.value?.username !== snapshot.viewer.username) notice.value = undefined
}, { flush: 'sync' })
watch(readUnauthorized, (unauthorized) => {
  if (unauthorized) void router.replace('/login')
})
onUnmounted(() => mutation?.abort())

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  notice.value = undefined
  announceSessionChange(false)
  await router.replace('/')
})

async function act(message: string, work: (username: string, signal: AbortSignal) => Promise<unknown>) {
  const username = state.value?.viewer.username
  if (!username || busy.value || signingOut.value) return
  const request = new AbortController()
  mutation = request
  busy.value = true
  formError.value = ''
  notice.value = undefined
  try {
    await work(username, request.signal)
    if (request.signal.aborted) return
    notice.value = { username, text: message }
    await refresh()
  } catch (failure) {
    if (request.signal.aborted) return
    const error = failure instanceof ApiError ? failure : undefined
    if (error?.status === 401) { announceSessionChange(); return }
    if (error?.status === 403) {
      notice.value = { username, text: '权限或会话已变化，请确认后再试。' }
      await refresh()
      return
    }
    formError.value = error?.code === 'INVALID_LAN_ORIGIN' ? '内网入口格式不正确，请检查协议、主机和端口。'
      : error?.code === 'LAST_ACTIVE_ADMIN' ? '不能停用最后一个有效管理员。'
      : error?.code === 'ACCOUNT_NOT_FOUND' ? '账号已不可用，请刷新列表。'
      : '本次操作未完成，请稍后重试。'
  } finally {
    if (mutation === request) { mutation = undefined; busy.value = false }
  }
}

function submitSite() {
  const proposed = { registrationOpen: registrationOpen.value,
    lanOrigins: lanOrigins.value.split(/\r?\n/).map(value => value.trim()).filter(Boolean) }
  void act('站点设置已保存。', (username, signal) => saveAdminSite(username, proposed, signal))
}

function submitConfirmation() {
  const action = confirmation.value
  if (!action) return
  const label = statusDescription.value
  if (action.kind === 'revoke') {
    void act('已撤销该账号的旧会话。', (username, signal) => revokeManagedAccountSessions(username, action.user.id, signal))
  } else {
    const status = action.user.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
    void act(`${label}成功。`, (username, signal) => changeManagedAccountStatus(username, action.user.id, status, signal))
  }
}

function searchUsers() {
  if (busy.value || signingOut.value) return
  query.value = search.value.trim()
  userPage.value = 1
  void refresh()
}

function changePage(kind: 'users' | 'audit', direction: number) {
  if (busy.value || signingOut.value) return
  const page = kind === 'users' ? userPage : auditPage
  page.value += direction
  void refresh()
}
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="state?.viewer" :signing-out="signingOut || busy" navigation @logout="signOut" />
    <main id="main-content" class="document-page admin-page" tabindex="-1" :aria-busy="pending">
      <h1>站点管理</h1>
      <p v-if="pending" role="status">正在加载管理信息…</p>
      <p v-else-if="accessDenied" role="alert">仅站点管理员可访问此页面。</p>
      <template v-else-if="error && !readUnauthorized">
        <p role="alert">暂时无法加载管理信息，请检查连接后重试。</p>
        <button class="outline-link" type="button" @click="refresh">重试</button>
      </template>
      <template v-else-if="state">
        <p><RouterLink class="outline-link" to="/workspace/admin/plugins">组件库</RouterLink></p>
        <p v-if="notice?.username === state.viewer.username" role="status">{{ notice.text }}</p>
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
        <p v-if="signOutFailed" role="alert">暂时无法确认退出，请重试。</p>
        <section aria-labelledby="site-controls">
          <h2 id="site-controls">站点设置</h2>
          <form class="admin-form" method="post" @submit.prevent="submitSite">
            <label class="check-field"><input v-model="registrationOpen" type="checkbox" :disabled="busy || signingOut" />开放自助注册</label>
            <label for="lan-origins">内网入口</label>
            <textarea id="lan-origins" v-model="lanOrigins" rows="4" aria-describedby="lan-origins-help" :disabled="busy || signingOut" />
            <small id="lan-origins-help">一行一个浏览器用来访问 webStation 的 HTTP(S) 来源，例如 http://nas.local:8080。协议、主机和端口须完整匹配；不要填卡片目标地址或网段。此规则只用于选择导航地址，不授予权限。留空可清除全部入口。</small>
            <button type="submit" class="outline-link" :disabled="busy || signingOut">保存站点设置</button>
          </form>
        </section>

        <section aria-labelledby="account-list">
          <h2 id="account-list">账号管理</h2>
          <form class="admin-search" method="get" @submit.prevent="searchUsers">
            <label for="account-query">用户名搜索</label>
            <input id="account-query" v-model="search" maxlength="32" :disabled="busy || signingOut" />
            <button type="submit" class="outline-link" :disabled="busy || signingOut">搜索</button>
          </form>
          <div v-if="confirmation" class="status-panel admin-confirm" role="group" aria-label="操作确认">
            <p>确认对 {{ confirmation.user.username }} 执行「{{ statusDescription }}」？</p>
            <button type="button" :disabled="busy || signingOut" @click="confirmation = undefined">取消</button>
            <button type="button" :disabled="busy || signingOut" @click="submitConfirmation">确认{{ statusDescription }}</button>
          </div>
          <p v-if="!state.users.items.length">没有符合条件的账号。</p>
          <div v-else class="admin-table-wrap">
            <table class="admin-table">
              <thead><tr><th scope="col">用户名</th><th scope="col">角色</th><th scope="col">状态</th><th scope="col">创建时间</th><th scope="col">操作</th></tr></thead>
              <tbody>
                <tr v-for="user in state.users.items" :key="user.id">
                  <th scope="row">{{ user.username }}</th><td>{{ user.role === 'ADMIN' ? '管理员' : '普通用户' }}</td>
                  <td>{{ user.status === 'ACTIVE' ? '已启用' : '已停用' }}</td><td>{{ dateLabel(user.createdAt) }}</td>
                  <td class="admin-row-actions">
                    <button type="button" class="outline-link" :disabled="busy || signingOut" @click="confirmation = { user, kind: 'status' }">
                      {{ user.status === 'ACTIVE' ? '停用' : '恢复' }}
                    </button>
                    <button type="button" class="outline-link" :disabled="busy || signingOut" @click="confirmation = { user, kind: 'revoke' }">撤销会话</button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
          <nav class="admin-pages" aria-label="账号分页">
            <button type="button" class="outline-link" :disabled="busy || signingOut || userPage === 1" @click="changePage('users', -1)">上一页</button>
            <span>第 {{ state.users.page }} 页</span>
            <button type="button" class="outline-link" :disabled="busy || signingOut || !state.users.hasMore" @click="changePage('users', 1)">下一页</button>
          </nav>
        </section>

        <section aria-labelledby="audit-list">
          <h2 id="audit-list">审计记录</h2>
          <p v-if="!state.audit.items.length">暂无管理操作记录。</p>
          <div v-else class="admin-table-wrap">
            <table class="admin-table">
              <thead><tr><th scope="col">时间</th><th scope="col">操作者</th><th scope="col">操作</th><th scope="col">对象</th><th scope="col">结果</th></tr></thead>
              <tbody>
                <tr v-for="entry in state.audit.items" :key="entry.id">
                  <td>{{ dateLabel(entry.createdAt) }}</td><td>{{ entry.actorUsername }}</td>
                  <td>{{ auditActions[entry.action] ?? entry.action }}</td><td>{{ entry.targetUsername ?? entry.targetPluginType ?? '—' }}</td>
                  <td>{{ entry.outcome === 'SUCCESS' ? '成功' : `失败（${entry.resultCode}）` }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <nav class="admin-pages" aria-label="审计分页">
            <button type="button" class="outline-link" :disabled="busy || signingOut || auditPage === 1" @click="changePage('audit', -1)">上一页</button>
            <span>第 {{ state.audit.page }} 页</span>
            <button type="button" class="outline-link" :disabled="busy || signingOut || !state.audit.hasMore" @click="changePage('audit', 1)">下一页</button>
          </nav>
        </section>
      </template>
      <p><RouterLink to="/workspace">返回个人后台</RouterLink></p>
    </main>
  </div>
</template>
