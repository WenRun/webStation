<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, commitWorkspaceImport, downloadWorkspaceBackup, loadSession, previewWorkspaceImport,
  type WorkspaceImportPreview, type WorkspaceRestoreResult } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationHeader from '../station/StationHeader.vue'

const MAX_FILE_SIZE = 16 * 1024 * 1024
const router = useRouter()
const { value: viewer, error, pending, refresh, clear } = useSessionRead(loadSession)
const file = shallowRef<File>()
const preview = shallowRef<WorkspaceImportPreview>()
const restored = shallowRef<WorkspaceRestoreResult>()
const confirming = ref(false)
const stale = ref(false)
const busy = ref(false), problem = ref(''), notice = ref('')
const warning = ref<HTMLElement>()
let operation: AbortController | undefined

function reset() {
  operation?.abort()
  operation = undefined
  file.value = preview.value = restored.value = undefined
  confirming.value = stale.value = busy.value = false
  problem.value = notice.value = ''
}
watch(viewer, reset, { flush: 'sync' })
watch(error, failure => { if (failure instanceof ApiError && failure.status === 401) void router.replace('/login') })
watchEffect(() => { document.title = `导入与导出 · ${viewer.value?.siteName ?? 'webStation'}` })
onUnmounted(reset)
const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  reset()
  clear()
  announceSessionChange(false)
  await router.replace('/')
})
const locked = computed(() => busy.value || signingOut.value)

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
  problem.value = notice.value = ''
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
    notice.value = '已发起备份下载，请妥善保管。'
  })
}

function inspect() {
  const chosen = file.value
  if (!chosen || locked.value) return
  preview.value = restored.value = undefined
  confirming.value = stale.value = false
  void run(async (username, signal) => {
    const result = await previewWorkspaceImport(username, chosen, signal)
    if (!signal.aborted) preview.value = result
  })
}

function ask() {
  if (!preview.value || stale.value || locked.value) return
  confirming.value = true
  void nextTick(() => warning.value?.focus())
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
  })
}
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="viewer" :signing-out="locked" navigation @logout="signOut" />
    <main id="main-content" class="document-page backup-page" tabindex="-1" :aria-busy="pending || locked">
      <h1>导入与导出</h1>
      <p v-if="pending" role="status">正在验证会话…</p>
      <template v-else-if="viewer">
        <p v-if="notice" role="status">{{ notice }}</p>
        <p v-if="problem" class="form-error" role="alert">{{ problem }}</p>
        <p v-if="signOutFailed" role="alert">暂时无法退出，请稍后重试。</p>
        <section class="backup-panel" aria-labelledby="export-title">
          <h2 id="export-title">导出个人配置</h2>
          <p>下载已保存的布局、卡片（含未放置）与卡片图标。不包含账号、会话、头像、站点外观或草稿。</p>
          <p>文件可能包含私有地址或卡片内容，请妥善保管。</p>
          <button type="button" class="outline-link" :disabled="locked" @click="download">下载 JSON</button>
        </section>
        <section class="backup-panel" aria-labelledby="import-title">
          <h2 id="import-title">恢复个人配置</h2>
          <p id="file-hint">支持正式 24 列版本 1 JSON，最大 16 MiB。预检不修改当前配置。旧版原型文件、整站备份和书签 HTML 不在此入口支持。</p>
          <label for="backup-file">选择个人备份 JSON</label>
          <input id="backup-file" type="file" accept=".json,application/json" aria-describedby="file-hint" :disabled="locked" @change="choose" />
          <p v-if="file" class="backup-filename">已选择：{{ file.name }}</p>
          <button type="button" class="outline-link" :disabled="!file || locked" @click="inspect">预检备份</button>
          <div v-if="preview" class="backup-summary">
            <h3>预检通过</h3>
            <p>将恢复 {{ preview.cardCount }} 张卡片（已放置 {{ preview.placedCount }} 张，未放置 {{ preview.unplacedCount }} 张）和 {{ preview.iconCount }} 个图标。</p>
            <p>将替换当前 {{ preview.replaceCardCount }} 张卡片和 {{ preview.replacePlacedCount }} 个布局位置。恢复后的卡片一律为私有；个人资料及站点外观保持不变。</p>
            <p>预检单 {{ Math.ceil(preview.expiresInSeconds / 60) }} 分钟内有效。</p>
            <button v-if="!confirming" type="button" class="outline-link" :disabled="locked || stale" @click="ask">继续恢复</button>
            <div v-else ref="warning" class="backup-confirm" role="group" aria-label="确认替换个人配置" tabindex="-1">
              <p><strong>此操作会整体替换现有卡片与布局。</strong> 建议先下载当前备份，确认无误后再继续。</p>
              <div class="backup-actions">
                <button type="button" class="outline-link" :disabled="locked" @click="confirming = false">返回预检</button>
                <button type="button" class="outline-link" :disabled="locked || stale" @click="apply">确认替换并恢复</button>
              </div>
            </div>
          </div>
          <p v-if="restored" role="status">恢复成功：{{ restored.cardCount }} 张卡片，{{ restored.placedCount }} 个位置。已公开的旧卡片不再展示。</p>
        </section>
        <p class="backup-actions"><RouterLink to="/workspace/cards">查看个人卡片</RouterLink><RouterLink to="/workspace/layout">查看布局</RouterLink></p>
      </template>
      <template v-else-if="error">
        <p role="alert">暂时无法验证会话，请稍后重试。</p>
        <button type="button" class="outline-link" @click="refresh">重试</button>
      </template>
    </main>
  </div>
</template>

<style scoped>
.backup-page { max-width: 820px; }
.backup-panel { margin-top: 14px; padding: 14px; border: 1px solid var(--border); border-radius: 10px; }
.backup-panel h2 { margin: 0; }
.backup-panel input { display: block; margin: 8px 0; max-width: 100%; }
.backup-filename { overflow-wrap: anywhere; }
.backup-summary { margin-top: 10px; border-top: 1px solid var(--border); }
.backup-confirm { border: 1px solid var(--border); border-radius: 8px; padding: 10px; margin: 8px 0; background: #fff7e7; }
.backup-actions { display: flex; flex-wrap: wrap; gap: 8px 16px; }
</style>
