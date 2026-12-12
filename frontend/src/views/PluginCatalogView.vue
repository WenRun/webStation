<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, loadAdminPlugins, loadSession, savePluginDefaults, savePluginListing, type PluginCatalogEntry } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import { COLUMNS, MAX_ROWS } from '../station/grid'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const { value: state, pending, error, refresh, clear } = useSessionRead(async signal => {
  const viewer = await loadSession(signal)
  if (!viewer.canManageSite) throw new ApiError(403, null, 'FORBIDDEN')
  return { viewer, plugins: await loadAdminPlugins(signal) }
})
const editing = shallowRef<PluginCatalogEntry>()
const confirmation = shallowRef<PluginCatalogEntry>()
const editName = ref(''), editDescription = ref(''), editStyle = ref('')
const editWidth = ref<number | string>(1), editHeight = ref<number | string>(1)
const prompt = ref<HTMLElement>()
const busy = ref(false), conflict = ref(false), notice = ref(''), problem = ref('')
let operation: AbortController | undefined

function clearDraft() {
  editing.value = confirmation.value = undefined
  editName.value = editDescription.value = editStyle.value = ''
  editWidth.value = editHeight.value = 1
}

watch(state, value => {
  operation?.abort()
  operation = undefined
  busy.value = conflict.value = false
  problem.value = ''
  clearDraft()
  if (!value) notice.value = ''
}, { flush: 'sync' })
watch(error, failure => { if (failure instanceof ApiError && failure.status === 401) void router.replace('/login') })
watchEffect(() => { document.title = `组件库 · ${state.value?.viewer.siteName ?? 'webStation'}` })
onUnmounted(() => { operation?.abort(); clearDraft() })

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  announceSessionChange(false)
  await router.replace('/')
})
const locked = computed(() => busy.value || signingOut.value)
const listLocked = computed(() => locked.value || !!editing.value || !!confirmation.value || conflict.value)

function configure(entry: PluginCatalogEntry) {
  if (listLocked.value) return
  const template = entry.template
  editing.value = entry
  editName.value = template.name
  editDescription.value = template.description
  editStyle.value = template.defaultStyle
  editWidth.value = template.defaultSize.w
  editHeight.value = template.defaultSize.h
  notice.value = problem.value = ''
}

function askDelist(entry: PluginCatalogEntry) {
  if (listLocked.value || !entry.listed) return
  confirmation.value = entry
  notice.value = problem.value = ''
  void nextTick(() => prompt.value?.focus())
}

async function run(message: string, save: (username: string, signal: AbortSignal) => Promise<PluginCatalogEntry>) {
  const current = state.value
  if (!current || locked.value || conflict.value) return
  const request = new AbortController()
  operation = request
  busy.value = true
  notice.value = problem.value = ''
  try {
    const updated = await save(current.viewer.username, request.signal)
    if (request.signal.aborted) return
    state.value = { ...current, plugins: current.plugins.map(row => row.template.type === updated.template.type ? updated : row) }
    notice.value = message
  } catch (failure) {
    if (request.signal.aborted) return
    const api = failure instanceof ApiError ? failure : undefined
    if (api?.status === 401) { clear(); announceSessionChange(); void router.replace('/login'); return }
    if (api?.status === 403) { void refresh(); return }
    conflict.value = api?.code === 'PLUGIN_CATALOG_CONFLICT'
    problem.value = conflict.value ? '该组件已在别处修改，请重新载入后操作。'
      : api?.code === 'INVALID_PLUGIN_DEFAULTS' ? '请检查名称、说明、默认样式和尺寸。'
      : '暂时无法完成组件维护，请稍后重试。'
  } finally {
    if (operation === request) { operation = undefined; busy.value = false }
  }
}

function submit() {
  const entry = editing.value
  if (!entry) return
  const w = Number(editWidth.value), h = Number(editHeight.value)
  if (!Number.isInteger(w) || !Number.isInteger(h) || w < entry.template.minSize.w || w > COLUMNS
      || h < entry.template.minSize.h || h > MAX_ROWS) { problem.value = '请输入组件允许范围内的整数宽高。'; return }
  void run('组件默认值已保存。', (username, signal) => savePluginDefaults(username, entry.template.type, entry.revision, {
    name: editName.value, description: editDescription.value, defaultStyle: editStyle.value, defaultWidth: w, defaultHeight: h,
  }, signal))
}

function listing(entry: PluginCatalogEntry, listed: boolean) {
  const confirmed = !listed && confirmation.value === entry
  if (!listed && !confirmed || listed && listLocked.value) return
  void run(listed ? '组件已重新上架，原默认设置已恢复使用。' : '组件已下架。已有卡片仍可使用。',
    (username, signal) => savePluginListing(username, entry.template.type, entry.revision, listed, confirmed, signal))
}
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="state?.viewer" :signing-out="locked" navigation @logout="signOut" />
    <main id="main-content" class="document-page catalog-page" tabindex="-1" :aria-busy="pending || locked">
      <h1>组件库</h1>
      <p v-if="pending" role="status">正在载入组件目录…</p>
      <p v-else-if="error instanceof ApiError && error.status === 403" role="alert">仅站点管理员可维护组件库。</p>
      <template v-else-if="state">
        <p>仅管理随应用发布的组件。默认值只用于新建，下架不会改变已有卡片或撤销公开。</p>
        <p v-if="notice" role="status">{{ notice }}</p>
        <p v-if="problem" class="form-error" role="alert">{{ problem }}</p>
        <p v-if="signOutFailed" role="alert">暂时无法退出，请稍后重试。</p>
        <button v-if="conflict" class="outline-link" type="button" :disabled="locked" @click="refresh">重新载入组件目录</button>
        <ul class="catalog-list">
          <li v-for="row in state.plugins" :key="row.template.type" class="catalog-panel">
            <h2>{{ row.template.name }} · {{ row.listed ? '已上架' : '已下架' }}</h2>
            <p>{{ row.template.description }}</p>
            <p>标识：<code>{{ row.template.type }}</code> · 组件版本：{{ row.template.releaseVersion }} · 配置版本：{{ row.template.configVersion }}</p>
            <p>默认样式：{{ row.template.styles.find(style => style.id === row.template.defaultStyle)?.label }} · 默认尺寸：{{ row.template.defaultSize.w }} × {{ row.template.defaultSize.h }}</p>
            <div class="catalog-actions">
              <button class="outline-link" type="button" :disabled="listLocked" @click="configure(row)">编辑默认值</button>
              <button v-if="row.listed" class="outline-link" type="button" :disabled="listLocked" @click="askDelist(row)">下架</button>
              <button v-else class="outline-link" type="button" :disabled="listLocked" @click="listing(row, true)">重新上架</button>
            </div>
          </li>
        </ul>
        <form v-if="editing" class="catalog-panel catalog-form" @submit.prevent="submit">
          <h2>编辑组件默认值</h2>
          <label for="plugin-name">组件名称</label>
          <input id="plugin-name" v-model="editName" required maxlength="128" :disabled="locked || conflict" />
          <label for="plugin-description">组件说明</label>
          <input id="plugin-description" v-model="editDescription" maxlength="400" :disabled="locked || conflict" />
          <label for="plugin-style">默认样式</label>
          <select id="plugin-style" v-model="editStyle" :disabled="locked || conflict">
            <option v-for="style in editing.template.styles" :key="style.id" :value="style.id">{{ style.label }}</option>
          </select>
          <label for="plugin-width">默认宽度（列）</label>
          <input id="plugin-width" v-model.number="editWidth" type="number" :min="editing.template.minSize.w" :max="COLUMNS" step="1" required :disabled="locked || conflict" />
          <label for="plugin-height">默认高度（行）</label>
          <input id="plugin-height" v-model.number="editHeight" type="number" :min="editing.template.minSize.h" :max="MAX_ROWS" step="1" required :disabled="locked || conflict" />
          <div class="catalog-actions">
            <button class="outline-link" type="submit" :disabled="locked || conflict">保存默认值</button>
            <button class="outline-link" type="button" :disabled="locked" @click="clearDraft">取消编辑</button>
          </div>
        </form>
        <div v-if="confirmation" ref="prompt" class="catalog-panel" role="group" aria-label="确认组件下架" tabindex="-1">
          <h2>下架「{{ confirmation.template.name }}」？</h2>
          <p>下架后不能新建此类卡片，已打开的新增表单也会被拒绝。已有卡片仍可展示、编辑和重新摆放。</p>
          <div class="catalog-actions">
            <button class="outline-link" type="button" :disabled="locked" @click="clearDraft">继续上架</button>
            <button class="outline-link" type="button" :disabled="locked || conflict" @click="listing(confirmation, false)">确认下架</button>
          </div>
        </div>
      </template>
      <p v-else-if="error" role="alert">组件目录暂不可读，请稍后重试。</p>
      <p><RouterLink to="/workspace/admin">返回站点管理</RouterLink></p>
    </main>
  </div>
</template>

<style scoped>
.catalog-page { max-width: 880px; }
.catalog-list { list-style: none; padding: 0; }
.catalog-panel { border: 1px solid var(--border); border-radius: 10px; margin: 12px 0; padding: 16px; overflow-wrap: anywhere; }
.catalog-panel h2 { margin-top: 0; }
.catalog-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.catalog-form { display: grid; gap: 8px; }
.catalog-form :is(input, select) { width: 100%; min-width: 0; padding: 6px 8px; border: 1px solid var(--border); border-radius: 6px; font: inherit; }
</style>
