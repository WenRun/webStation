<script setup lang="ts">
import { computed, onUnmounted, ref, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import {
  ApiError, changeManagedAccountStatus, loadAdminAudit, loadAdminSite, loadManagedAccounts,
  revokeManagedAccountSessions, saveAdminSite,
} from '../app/api'
import type { ManagedAccount } from '../app/api'
import { announceSessionChange } from '../app/session'
import ConfirmDialog from '../app/dialog/ConfirmDialog.vue'
import StationIcon from '../app/StationIcon.vue'
import { notify } from '../app/toast'
import PageHeading from '../workspace/PageHeading.vue'
import { useAdminRead } from '../workspace/context'

const SEARCH_DELAY = 250
const router = useRouter()
const search = ref('')
const query = ref('')
const userPage = ref(1)
const auditPage = ref(1)
const registrationOpen = ref(false)
const lanOrigins = ref('')
const busy = ref(false)
const formError = ref('')
const confirmation = ref<{ user: ManagedAccount; kind: 'status' | 'revoke' }>()
let mutation: AbortController | undefined
let typing: ReturnType<typeof setTimeout> | undefined
// 文本框里尚未保存的入口草稿及其基准（账号、当时服务端的入口列表）。同一账号重新读取且服务端入口未变时保留草稿，
// 例如切换注册开关之后；换账号或服务端入口已被别处修改时改用服务端内容。
let originDraft: { owner: string; saved: string[] } | undefined

// 管理员身份由后台外壳的会话确定；非管理员统一按 403 展示。
const { value: state, error, pending, refresh } = useAdminRead(async (viewer, signal) => {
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
const formatDate = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium' })
const formatMoment = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })

function dateLabel(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : formatDate.format(date)
}
function momentLabel(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '—' : formatMoment.format(date)
}
function sameOrigins(a: readonly string[], b: readonly string[]) {
  return a.length === b.length && a.every((origin, index) => origin === b[index])
}

watchEffect(() => { document.title = `站点管理 · ${state.value?.viewer?.siteName ?? 'webStation'}` })
watch(state, (snapshot) => {
  mutation?.abort()
  mutation = undefined
  busy.value = false
  registrationOpen.value = snapshot?.site.registrationOpen ?? false
  confirmation.value = undefined
  formError.value = ''
  if (!snapshot) return
  const origins = snapshot.site.lanOrigins
  if (!(originDraft && originDraft.owner === snapshot.viewer.username && sameOrigins(origins, originDraft.saved))) {
    lanOrigins.value = origins.join('\n')
  }
  originDraft = { owner: snapshot.viewer.username, saved: origins }
}, { flush: 'sync' })
watch(readUnauthorized, (unauthorized) => {
  if (unauthorized) void router.replace('/login')
})
onUnmounted(() => { mutation?.abort(); clearTimeout(typing) })

async function act(message: string, work: (username: string, signal: AbortSignal) => Promise<unknown>) {
  const username = state.value?.viewer.username
  if (!username || busy.value) return
  const request = new AbortController()
  mutation = request
  busy.value = true
  formError.value = ''
  try {
    await work(username, request.signal)
    if (request.signal.aborted) return
    notify(message)
    await refresh()
  } catch (failure) {
    if (request.signal.aborted) return
    const error = failure instanceof ApiError ? failure : undefined
    if (error?.status === 401) { announceSessionChange(); return }
    if (error?.status === 403) {
      notify('权限或会话已变化，请确认后再试。')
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

// 注册开关即时保存；提交的是服务端最近保存的入口列表，不带上文本框里尚未保存的修改。
function toggleRegistration() {
  const site = state.value?.site
  if (!site) return
  const next = !site.registrationOpen
  void act(next ? '已开放自助注册。' : '已暂停自助注册。', (username, signal) =>
    saveAdminSite(username, { registrationOpen: next, lanOrigins: site.lanOrigins }, signal))
}

function submitOrigins() {
  const site = state.value?.site
  if (!site) return
  const proposed = { registrationOpen: site.registrationOpen,
    lanOrigins: lanOrigins.value.split(/\r?\n/).map(value => value.trim()).filter(Boolean) }
  void act('内网入口已保存。', (username, signal) => saveAdminSite(username, proposed, signal))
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
  clearTimeout(typing)
  typing = setTimeout(() => {
    if (busy.value) return
    query.value = search.value.trim()
    userPage.value = 1
    void refresh()
  }, SEARCH_DELAY)
}

function changePage(kind: 'users' | 'audit', direction: number) {
  if (busy.value) return
  const page = kind === 'users' ? userPage : auditPage
  page.value += direction
  void refresh()
}
</script>

<template>
  <PageHeading title="站点管理" lead="管理注册、账号状态与站点内网入口。" />
  <p v-if="pending" class="page-state" role="status">正在加载管理信息…</p>
  <p v-else-if="accessDenied" class="page-state" role="alert">仅站点管理员可访问此页面。</p>
  <div v-else-if="error && !readUnauthorized" class="page-state">
    <p role="alert">暂时无法加载管理信息，请检查连接后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
  <template v-else-if="state">
    <p v-if="formError" class="form-error page-error" role="alert">{{ formError }}</p>
    <div class="settings-grid site-settings-top">
      <section class="panel setting-card" aria-labelledby="signup-title">
        <h2 id="signup-title">开放注册</h2>
        <p>暂停注册不影响已有账号登录。切换后立即保存。</p>
        <button class="button switch" type="button" role="switch" aria-label="开放注册" :aria-checked="registrationOpen" :disabled="busy"
          @click="toggleRegistration">{{ registrationOpen ? '已开放 · 暂停注册' : '已暂停 · 开放注册' }}</button>
      </section>
      <form class="panel setting-card" method="post" aria-labelledby="origin-title" @submit.prevent="submitOrigins">
        <h2 id="origin-title">内网入口</h2>
        <p>一行一个浏览器访问 webStation 时使用的来源，需包含协议、主机和非默认端口（如有），例如 http://nas.local:8080。只用于选择导航地址，不授予权限；留空可清除全部入口。</p>
        <label class="field">入口列表
          <textarea id="lan-origins" v-model="lanOrigins" rows="4" spellcheck="false" :disabled="busy" />
        </label>
        <button class="button primary" type="submit" :disabled="busy">保存入口</button>
      </form>
    </div>

    <section class="panel data-panel manage-users" aria-labelledby="users-title">
      <div class="panel-head"><h2 id="users-title">用户账号</h2></div>
      <div class="data-toolbar">
        <label class="search">
          <StationIcon name="search" />
          <input id="account-query" v-model="search" type="search" maxlength="32" aria-label="搜索用户名" placeholder="搜索用户名"
            autocomplete="off" :disabled="busy" @input="searchUsers" />
        </label>
      </div>
      <p v-if="!state.users.items.length" class="data-foot">没有符合条件的账号。</p>
      <div v-else class="data-table">
        <table>
          <thead>
            <tr><th scope="col">用户名</th><th scope="col">角色</th><th scope="col">状态</th><th scope="col">创建日期</th><th scope="col">操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="user in state.users.items" :key="user.id">
              <th scope="row"><strong>{{ user.username }}</strong></th>
              <td>{{ user.role === 'ADMIN' ? '站点管理员' : '普通用户' }}</td>
              <td><span class="pill" :class="{ neutral: user.status !== 'ACTIVE' }">{{ user.status === 'ACTIVE' ? '正常' : '已停用' }}</span></td>
              <td>{{ dateLabel(user.createdAt) }}</td>
              <td>
                <!-- 唯一启用中的站点管理员不能停用：这一行只给说明文字，不放操作按钮。判断来自服务端，请求仍会被服务端拒绝。 -->
                <span v-if="user.id === state.users.lastActiveAdminId" class="small-note">最后一个站点管理员</span>
                <div v-else class="inline">
                  <button class="button compact" type="button" :disabled="busy" :aria-label="`撤销 ${user.username} 的会话`"
                    @click="confirmation = { user, kind: 'revoke' }">撤销会话</button>
                  <button class="button compact" :class="{ danger: user.status === 'ACTIVE' }" type="button" :disabled="busy"
                    :aria-label="`${user.status === 'ACTIVE' ? '停用' : '恢复'} ${user.username}`"
                    @click="confirmation = { user, kind: 'status' }">{{ user.status === 'ACTIVE' ? '停用' : '恢复' }}</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer class="data-foot">
        <nav class="pager" aria-label="账号分页">
          <button class="button" type="button" :disabled="busy || userPage === 1" @click="changePage('users', -1)">上一页</button>
          <span>第 {{ state.users.page }} 页</span>
          <button class="button" type="button" :disabled="busy || !state.users.hasMore" @click="changePage('users', 1)">下一页</button>
        </nav>
      </footer>
    </section>

    <section class="panel data-panel manage-users" aria-labelledby="audit-title">
      <div class="panel-head"><h2 id="audit-title">近期操作</h2></div>
      <p v-if="!state.audit.items.length" class="data-foot">暂无管理操作记录。</p>
      <div v-else class="data-table">
        <table>
          <thead>
            <tr><th scope="col">时间</th><th scope="col">操作者</th><th scope="col">操作</th><th scope="col">对象</th><th scope="col">结果</th></tr>
          </thead>
          <tbody>
            <tr v-for="entry in state.audit.items" :key="entry.id">
              <td>{{ momentLabel(entry.createdAt) }}</td>
              <td><strong>{{ entry.actorUsername }}</strong></td>
              <td>{{ auditActions[entry.action] ?? entry.action }}</td>
              <td>{{ entry.targetUsername ?? entry.targetPluginType ?? '—' }}</td>
              <td>
                <span class="pill" :class="{ warn: entry.outcome !== 'SUCCESS' }">{{ entry.outcome === 'SUCCESS' ? '成功' : `失败（${entry.resultCode}）` }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer class="data-foot">
        <nav class="pager" aria-label="审计分页">
          <button class="button" type="button" :disabled="busy || auditPage === 1" @click="changePage('audit', -1)">上一页</button>
          <span>第 {{ state.audit.page }} 页</span>
          <button class="button" type="button" :disabled="busy || !state.audit.hasMore" @click="changePage('audit', 1)">下一页</button>
        </nav>
      </footer>
    </section>

    <ConfirmDialog v-if="confirmation" :title="statusDescription" :message="`确认对 ${confirmation.user.username} 执行「${statusDescription}」？`"
      :confirm-label="`确认${statusDescription}`" :danger="confirmation.kind === 'status' && confirmation.user.status === 'ACTIVE'"
      :busy="busy" @confirm="submitConfirmation" @cancel="confirmation = undefined" />
  </template>
</template>
