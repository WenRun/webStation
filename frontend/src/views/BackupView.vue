<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, commitWorkspaceImport, downloadWorkspaceBackup, previewWorkspaceImport,
  type WorkspaceImportPreview, type WorkspaceRestoreResult } from '../app/api'
import { announceSessionChange } from '../app/session'
import AppDialog from '../app/dialog/AppDialog.vue'
import { notify } from '../app/toast'
import PageHeading from '../workspace/PageHeading.vue'
import { injectWorkspace } from '../workspace/context'

const MAX_FILE_SIZE = 16 * 1024 * 1024
const router = useRouter()
// 会话由后台外壳统一读取；本页只用它判断是否已登录和取得当前用户名。
const { session: { value: viewer, error, pending, refresh, clear } } = injectWorkspace()
const file = shallowRef<File>()
const preview = shallowRef<WorkspaceImportPreview>()
const restored = shallowRef<WorkspaceRestoreResult>()
const confirming = ref(false)
const stale = ref(false)
const busy = ref(false), problem = ref('')
let operation: AbortController | undefined

function reset() {
  operation?.abort()
  operation = undefined
  file.value = preview.value = restored.value = undefined
  confirming.value = stale.value = busy.value = false
  problem.value = ''
}
watch(viewer, reset, { flush: 'sync' })
watch(error, failure => { if (failure instanceof ApiError && failure.status === 401) void router.replace('/login') })
watchEffect(() => { document.title = `导入与导出 · ${viewer.value?.siteName ?? 'webStation'}` })
onUnmounted(reset)
const locked = computed(() => busy.value)

function choose(event: Event) {
  const input = event.currentTarget as HTMLInputElement
  const selected = input.files?.[0]
  input.value = ''
  if (!selected || !viewer.value || locked.value) return
  reset()
  if (!selected.size || selected.size > MAX_FILE_SIZE) {
    problem.value = '请选择不超过 16 MiB 的非空备份文件。'
    return
  }
  file.value = selected
}

async function run(task: (username: string, signal: AbortSignal) => Promise<void>) {
  const username = viewer.value?.username
  if (!username || locked.value) return
  const request = new AbortController()
  operation = request
  busy.value = true
  problem.value = ''
  try {
    await task(username, request.signal)
  } catch (failure) {
    if (request.signal.aborted) return
    const api = failure instanceof ApiError ? failure : undefined
    if (api?.status === 401) { clear(); announceSessionChange(); void router.replace('/login'); return }
    const code = api?.code ?? ''
    if (['REVISION_CONFLICT', 'IMPORT_EXPIRED', 'IMPORT_NOT_FOUND', 'IMPORT_PAYLOAD_CHANGED'].includes(code)) {
      stale.value = true
      confirming.value = false
    }
    const messages: Record<string, string> = {
      BACKUP_TOO_LARGE: '备份文件不能超过 16 MiB。', BACKUP_INVALID_JSON: '无法读取 JSON，请检查文件是否有误或字段重复。',
      BACKUP_UNSUPPORTED_FORMAT: '只支持正式 24 列、版本 1 的个人配置 JSON。',
      BACKUP_UNSUPPORTED_PLUGIN: '备份包含未安装的组件类型或不支持的配置版本。',
      BACKUP_INVALID_DOCUMENT: '备份字段、文件内引用或列表数量不合规。',
      BACKUP_INVALID_ICON: '备份包含损坏、超限或格式不支持的图标。',
      BACKUP_ICON_UNAVAILABLE: '现有卡片绑定了无法读取的图标，无法完整导出。',
      INVALID_CARD_URL: '备份包含不合规的链接地址。', INVALID_CARD_TITLE: '备份包含不合规的卡片名称。',
      INVALID_CARD_STYLE: '备份包含不支持的卡片样式。', GRID_OVERLAP: '备份的网格位置有重叠。',
      GRID_BOUNDS: '备份中有卡片超出 24 列网格范围。', GRID_MIN_SIZE: '备份中有卡片小于组件要求的尺寸。',
      CARD_COUNT_LIMIT: '备份超过 1,000 张卡片上限。', CARD_DATA_LIMIT: '备份的卡片资料合计超过 2 MiB。',
      REVISION_CONFLICT: '目标工作区已发生变更，请重新预检再确认。', IMPORT_EXPIRED: '预检已过期，请重新预检。',
      IMPORT_NOT_FOUND: '预检单不存在或被替换，请重新预检。', IMPORT_PAYLOAD_CHANGED: '暂存文件不可用，请重新预检。',
      IMPORT_STORAGE_LIMIT: '备份暂存空间已满，请稍后再试。', MEDIA_ACCOUNT_LIMIT: '当前媒体额度不足，不能恢复本批卡片图标。',
      MEDIA_STORAGE_LIMIT: '站点图片存量已满，暂不能恢复图标。',
    }
    problem.value = messages[code] ?? (confirming.value
      ? '暂未收到恢复结果。可以使用同一预检单重试确认，不会重复恢复。'
      : '暂时无法完成备份操作，请稍后重试。')
  } finally {
    if (operation === request) { operation = undefined; busy.value = false }
  }
}

function download() {
  void run(async (username, signal) => {
    const data = await downloadWorkspaceBackup(username, signal)
    if (signal.aborted) return
    const url = URL.createObjectURL(data)
    const link = document.createElement('a')
    link.href = url
    link.download = 'webstation-workspace.json'
    document.body.append(link)
    try { link.click() } finally { link.remove(); window.setTimeout(() => URL.revokeObjectURL(url), 1000) }
    notify('已发起备份下载，请妥善保管。')
  })
}

function inspect() {
  const chosen = file.value
  if (!chosen || locked.value) return
  preview.value = restored.value = undefined
  confirming.value = stale.value = false
  void run(async (username, signal) => {
    const result = await previewWorkspaceImport(username, chosen, signal)
    if (!signal.aborted) {
      // 预检通过后在弹窗里展示摘要并等待明确确认；预检本身不改动任何数据。
      preview.value = result
      confirming.value = true
    }
  })
}

function cancelRestore() {
  confirming.value = false
  if (!restored.value) {
    // 放弃本次预检单；需要恢复时重新预检，避免沿用可能已过期的结果。
    preview.value = undefined
    stale.value = false
    problem.value = ''
  }
}

function apply() {
  const job = preview.value
  if (!job || !confirming.value || stale.value) return
  void run(async (username, signal) => {
    const result = await commitWorkspaceImport(username, job.id, signal)
    if (signal.aborted) return
    restored.value = result
    preview.value = file.value = undefined
    confirming.value = false
    notify(`恢复成功：${result.cardCount} 张卡片，${result.placedCount} 个位置。已公开的旧卡片不再展示。`)
  })
}
</script>

<template>
  <PageHeading title="导入与导出" lead="下载个人导航配置，或把之前导出的配置恢复到这个工作区。" />
  <p v-if="pending" class="page-state" role="status">正在验证会话…</p>
  <template v-else-if="viewer">
    <p v-if="problem" class="form-error page-error" role="alert">{{ problem }}</p>
    <div class="settings-grid">
      <section class="panel setting-card" aria-labelledby="export-title">
        <div class="setting-icon" aria-hidden="true">↓</div>
        <h2 id="export-title">导出个人配置</h2>
        <p>下载已保存的布局、卡片（含未放置）与卡片图标。不包含账号、会话、头像、站点外观或草稿。</p>
        <p class="import-warning">文件可能包含私有地址或卡片内容，请妥善保管。</p>
        <button class="button primary" type="button" :disabled="locked" @click="download">下载 JSON</button>
      </section>
      <section class="panel setting-card" aria-labelledby="import-title">
        <div class="setting-icon" aria-hidden="true">↑</div>
        <h2 id="import-title">恢复个人配置</h2>
        <p id="file-hint">支持正式 24 列版本 1 JSON，最大 16 MiB。预检不修改当前配置，确认后整体替换卡片和布局。旧版原型文件、整站备份和书签 HTML 不在此入口支持。</p>
        <label class="field">选择个人备份 JSON
          <input id="backup-file" type="file" accept=".json,application/json" aria-describedby="file-hint" :disabled="locked" @change="choose" />
        </label>
        <p v-if="file">已选择：{{ file.name }}</p>
        <button class="button" type="button" :disabled="!file || locked" @click="inspect">预检备份</button>
        <p v-if="restored" role="status">恢复成功：{{ restored.cardCount }} 张卡片，{{ restored.placedCount }} 个位置。已公开的旧卡片不再展示。</p>
      </section>
    </div>
    <AppDialog v-if="preview && confirming" title="确认替换个人配置"
      description="此操作会整体替换当前工作区的卡片与布局。建议先下载当前备份，确认无误后再继续。" :locked="busy" @close="cancelRestore">
      <dl class="import-summary">
        <div><dt>将恢复</dt><dd>{{ preview.cardCount }} 张卡片</dd></div>
        <div><dt>已放置 / 未放置</dt><dd>{{ preview.placedCount }} / {{ preview.unplacedCount }} 张</dd></div>
        <div><dt>卡片图标</dt><dd>{{ preview.iconCount }} 个</dd></div>
        <div><dt>将替换</dt><dd>{{ preview.replaceCardCount }} 张卡片、{{ preview.replacePlacedCount }} 个布局位置</dd></div>
        <div><dt>预检有效期</dt><dd>{{ Math.ceil(preview.expiresInSeconds / 60) }} 分钟</dd></div>
      </dl>
      <p>恢复后的卡片一律为私有；个人资料及站点外观保持不变。</p>
      <p v-if="problem" class="form-error" role="alert">{{ problem }}</p>
      <template #actions>
        <button class="button" type="button" autofocus :disabled="busy" @click="cancelRestore">取消</button>
        <button class="button danger" type="button" :disabled="busy || stale" @click="apply">确认替换并恢复</button>
      </template>
    </AppDialog>
  </template>
  <div v-else-if="error" class="page-state">
    <p role="alert">暂时无法验证会话，请稍后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
</template>
