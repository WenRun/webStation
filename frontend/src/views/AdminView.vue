<script setup lang="ts">
import { computed, onUnmounted, ref, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import {
  ApiError, changeManagedAccountStatus, loadAdminAudit, loadAdminSite, loadManagedAccounts,
  revokeManagedAccountSessions, saveAdminSite, testMediaStorage, loadQWeatherSettings, saveQWeatherSettings,
} from '../app/api'
import type { ManagedAccount, MediaStorageDraft, MediaStorageView, QWeatherDraft } from '../app/api'
import { announceSessionChange } from '../app/session'
import ConfirmDialog from '../app/dialog/ConfirmDialog.vue'
import StationIcon from '../app/StationIcon.vue'
import { notify } from '../app/toast'
import PageHeading from '../workspace/PageHeading.vue'
import QWeatherSettingsPanel from './QWeatherSettingsPanel.vue'
import { useAdminRead } from '../workspace/context'

const SEARCH_DELAY = 250
const router = useRouter()
const search = ref('')
const query = ref('')
const userPage = ref(1)
const auditPage = ref(1)
const registrationOpen = ref(false)
const storage = ref<MediaStorageDraft>({ backend: 'none' })
const weather = ref<QWeatherDraft>({ enabled: false, host: '', key: '', perMinute: 30 })
const busy = ref(false)
const formError = ref('')
const confirmation = ref<{ user: ManagedAccount; kind: 'status' | 'revoke' }>()
let mutation: AbortController | undefined
let typing: ReturnType<typeof setTimeout> | undefined

// 管理员身份由后台外壳的会话确定；非管理员统一按 403 展示。
const { value: state, error, pending, refresh } = useAdminRead(async (viewer, signal) => {
  const [site, users, audit, weatherSettings] = await Promise.all([
    loadAdminSite(signal), loadManagedAccounts(query.value, userPage.value, signal), loadAdminAudit(auditPage.value, signal),
    loadQWeatherSettings(signal),
  ])
  return { viewer, site, users, audit, weatherSettings }
})
const statusDescription = computed(() => confirmation.value?.kind === 'revoke' ? '撤销会话'
  : confirmation.value?.user.status === 'ACTIVE' ? '停用账号' : '恢复账号')
const accessDenied = computed(() => error.value instanceof ApiError && error.value.status === 403)
const readUnauthorized = computed(() => error.value instanceof ApiError && error.value.status === 401)
// LAN_ORIGINS_UPDATE 对应的功能已移除，标签保留给历史审计记录。
const auditActions: Record<string, string> = {
  GUEST_LAYOUT_PUBLISH: '发布访客首页',
  REGISTRATION_UPDATE: '更新开放注册', LAN_ORIGINS_UPDATE: '更新内网入口',
  ACCOUNT_STATUS_UPDATE: '修改账号状态', SESSIONS_REVOKE: '撤销会话',
  PLUGIN_DEFAULTS_UPDATE: '修改组件默认值', PLUGIN_DELIST: '下架组件', PLUGIN_RELIST: '重新上架组件',
  MEDIA_STORAGE_UPDATE: '更新图床配置', QWEATHER_UPDATE: '更新天气配置',
}
const backends: { value: MediaStorageDraft['backend']; label: string }[] = [
  { value: 'none', label: '本地磁盘（默认）' },
  { value: 's3', label: 'S3 兼容对象存储' },
  { value: 'webdav', label: 'WebDAV' },
  { value: 'imagehost', label: '自建图床 API' },
]
const stored = computed(() => state.value?.site.mediaStorage)
const probeStages: Record<string, string> = {
  backend: '存储类型缺少配置', put: '写入', get: '读回', delete: '删除',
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

watchEffect(() => { document.title = `站点管理 · ${state.value?.viewer?.siteName ?? 'webStation'}` })
watch(state, (snapshot) => {
  mutation?.abort()
  mutation = undefined
  busy.value = false
  registrationOpen.value = snapshot?.site.registrationOpen ?? false
  storage.value = toDraft(snapshot?.site.mediaStorage)
  weather.value = { enabled: snapshot?.weatherSettings.enabled ?? false, host: snapshot?.weatherSettings.host ?? '',
    key: '', perMinute: snapshot?.weatherSettings.perMinute ?? 30 }
  confirmation.value = undefined
  formError.value = ''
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
    formError.value = error?.code === 'LAST_ACTIVE_ADMIN' ? '不能停用最后一个有效管理员。'
      : error?.code === 'ACCOUNT_NOT_FOUND' ? '账号已不可用，请刷新列表。'
      : error?.code === 'QWEATHER_CONFIG_INVALID' ? '请检查 API Host、密钥和每分钟限额。'
      : error?.code === 'MEDIA_STORAGE_INVALID' ? '图床配置不完整或格式不正确。'
      : '本次操作未完成，请稍后重试。'
  } finally {
    if (mutation === request) { mutation = undefined; busy.value = false }
  }
}

// 注册开关即时保存；站点配置只有注册开关与图床两项。
function toggleRegistration() {
  const site = state.value?.site
  if (!site) return
  const next = !site.registrationOpen
  void act(next ? '已开放自助注册。' : '已暂停自助注册。', (username, signal) =>
    saveAdminSite(username, { registrationOpen: next }, signal))
}

/** 服务端视图转可写草稿：剥掉 xxxSet 标记，密钥留空表示沿用已存值。 */
function toDraft(view?: MediaStorageView): MediaStorageDraft {
  if (!view) return { backend: 'none' }
  const draft: MediaStorageDraft = { backend: view.backend }
  // 视图带 xxxSet 脱敏标记，必须逐字段转成可写草稿；整对象展开会把标记混进提交被白名单拒绝。
  if (view.s3) {
    draft.s3 = { endpoint: view.s3.endpoint, region: view.s3.region, bucket: view.s3.bucket,
      accessKey: view.s3.accessKey, secretKey: '', pathStyle: view.s3.pathStyle }
  }
  if (view.webdav) {
    draft.webdav = { baseUrl: view.webdav.baseUrl, username: view.webdav.username, password: '' }
  }
  if (view.imagehost) {
    draft.imagehost = { uploadUrl: view.imagehost.uploadUrl, fileField: view.imagehost.fileField,
      tokenHeader: view.imagehost.tokenHeader, token: '', urlField: view.imagehost.urlField }
  }
  return draft
}

// 切换后端类型时补齐对应分节的默认值，模板即可直接双向绑定。
watch(() => storage.value.backend, (backend) => {
  if (backend === 's3' && !storage.value.s3) {
    storage.value.s3 = { endpoint: '', region: '', bucket: '', accessKey: '', secretKey: '', pathStyle: true }
  }
  if (backend === 'webdav' && !storage.value.webdav) {
    storage.value.webdav = { baseUrl: '', username: '', password: '' }
  }
  if (backend === 'imagehost' && !storage.value.imagehost) {
    storage.value.imagehost = { uploadUrl: '', fileField: '', tokenHeader: '', token: '', urlField: '' }
  }
})

function saveWeather() {
  void act('天气配置已保存。', (username, signal) => saveQWeatherSettings(username, weather.value, signal))
}

function saveStorage() {
  void act('图床设置已保存。', (username, signal) => saveAdminSite(username, { mediaStorage: storage.value }, signal))
}

/** 连通性探测只验证连接，不落库，也不触发列表刷新。 */
async function probeStorage() {
  const username = state.value?.viewer.username
  if (!username || busy.value) return
  const request = new AbortController()
  mutation = request
  busy.value = true
  formError.value = ''
  try {
    const result = await testMediaStorage(username, storage.value, request.signal)
    if (request.signal.aborted) return
    if (result.ok) notify('连通性检查通过，图床可正常读写。')
    else {
      formError.value = `连通性检查未通过${result.failedStage ? `（${probeStages[result.failedStage] ?? result.failedStage}环节失败）` : ''}，请检查地址、密钥或网络后重试。`
    }
  } catch (failure) {
    if (request.signal.aborted) return
    const error = failure instanceof ApiError ? failure : undefined
    if (error?.status === 401) { announceSessionChange(); return }
    formError.value = error?.code === 'MEDIA_STORAGE_INVALID' ? '图床配置不完整或格式不正确。' : '本次检查未完成，请稍后重试。'
  } finally {
    if (mutation === request) { mutation = undefined; busy.value = false }
  }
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
  <PageHeading title="站点管理" lead="管理注册、天气、图床、账号状态与近期操作。" />
  <p v-if="pending" class="page-state" role="status">正在加载管理信息…</p>
  <p v-else-if="accessDenied" class="page-state" role="alert">仅站点管理员可访问此页面。</p>
  <div v-else-if="error && !readUnauthorized" class="page-state">
    <p role="alert">暂时无法加载管理信息，请检查连接后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
  <template v-else-if="state">
    <p v-if="formError" class="form-error page-error" role="alert">{{ formError }}</p>
    <section class="panel setting-card" aria-labelledby="signup-title">
      <h2 id="signup-title">开放注册</h2>
      <p>暂停注册不影响已有账号登录。切换后立即保存。</p>
      <button class="button switch" type="button" role="switch" aria-label="开放注册" :aria-checked="registrationOpen" :disabled="busy"
        @click="toggleRegistration">{{ registrationOpen ? '已开放 · 暂停注册' : '已暂停 · 开放注册' }}</button>
    </section>

    <QWeatherSettingsPanel v-model="weather" :busy="busy" :key-set="state.weatherSettings.keySet" @save="saveWeather" />

    <section class="panel setting-card media-storage" aria-labelledby="storage-title">
      <h2 id="storage-title">图床存储</h2>
      <p>配置后新上传的图片存入外部图床，仍经本站代理展示，不向访客暴露图床地址；未配置时使用服务器本地磁盘。已有图片按各自存入时的位置继续读取，不自动迁移。</p>
      <div class="field storage-backend">
        <label for="storage-backend">存储后端</label>
        <select id="storage-backend" v-model="storage.backend" :disabled="busy">
          <option v-for="item in backends" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
      </div>
      <div v-if="storage.s3" class="storage-fields">
        <div class="field">
          <label for="s3-endpoint">服务地址</label>
          <input id="s3-endpoint" v-model="storage.s3.endpoint" type="url" maxlength="512" placeholder="https://s3.example.com" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="s3-region">区域</label>
          <input id="s3-region" v-model="storage.s3.region" type="text" maxlength="64" placeholder="us-east-1" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="s3-bucket">存储桶</label>
          <input id="s3-bucket" v-model="storage.s3.bucket" type="text" maxlength="63" placeholder="webstation-media" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="s3-access">Access Key</label>
          <input id="s3-access" v-model="storage.s3.accessKey" type="text" maxlength="128" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="s3-secret">Secret Key</label>
          <input id="s3-secret" v-model="storage.s3.secretKey" type="password" maxlength="256" :placeholder="stored?.s3?.secretKeySet ? '已配置 · 留空保持不变' : ''" autocomplete="new-password" :disabled="busy" />
        </div>
        <label class="inline storage-check">
          <input v-model="storage.s3.pathStyle" type="checkbox" :disabled="busy" />
          <span>path-style 寻址（自建 MinIO 或网关常需要）</span>
        </label>
      </div>
      <div v-if="storage.webdav" class="storage-fields">
        <div class="field">
          <label for="dav-base">基础地址</label>
          <input id="dav-base" v-model="storage.webdav.baseUrl" type="url" maxlength="512" placeholder="https://dav.example.com/media/" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="dav-user">用户名</label>
          <input id="dav-user" v-model="storage.webdav.username" type="text" maxlength="128" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="dav-pass">密码</label>
          <input id="dav-pass" v-model="storage.webdav.password" type="password" maxlength="256" :placeholder="stored?.webdav?.passwordSet ? '已配置 · 留空保持不变' : ''" autocomplete="new-password" :disabled="busy" />
        </div>
      </div>
      <div v-if="storage.imagehost" class="storage-fields">
        <div class="field">
          <label for="host-upload">上传接口</label>
          <input id="host-upload" v-model="storage.imagehost.uploadUrl" type="url" maxlength="512" placeholder="https://img.example.com/api/v1/upload" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="host-token">访问令牌</label>
          <input id="host-token" v-model="storage.imagehost.token" type="password" maxlength="1024" :placeholder="stored?.imagehost?.tokenSet ? '已配置 · 留空保持不变' : '按图床要求填写，如 Bearer xxx'" autocomplete="new-password" :disabled="busy" />
        </div>
        <div class="field">
          <label for="host-token-header">令牌请求头</label>
          <input id="host-token-header" v-model="storage.imagehost.tokenHeader" type="text" maxlength="64" placeholder="Authorization" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="host-file">文件字段名</label>
          <input id="host-file" v-model="storage.imagehost.fileField" type="text" maxlength="64" placeholder="file" autocomplete="off" :disabled="busy" />
        </div>
        <div class="field">
          <label for="host-url">返回地址字段</label>
          <input id="host-url" v-model="storage.imagehost.urlField" type="text" maxlength="128" placeholder="data.links.url" autocomplete="off" :disabled="busy" />
          <p class="small-note">用点分路径从图床返回的 JSON 里提取图片地址，如 data.links.url。</p>
        </div>
      </div>
      <p class="small-note">密钥已保存时不回显，留空表示保持不变；自建图床 API 通常不提供删除接口，其远端文件在站点回收时不删除。配置更换后旧图床的连接信息建议保留，否则旧图可能无法继续展示。</p>
      <div class="inline storage-actions">
        <button class="button" type="button" :disabled="busy || storage.backend === 'none'" @click="probeStorage">测试连接</button>
        <button class="button primary" type="button" :disabled="busy" @click="saveStorage">保存图床设置</button>
      </div>
    </section>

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
