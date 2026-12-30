<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, loadAdminPlugins, savePluginDefaults, savePluginListing, type PluginCatalogEntry } from '../app/api'
import { announceSessionChange } from '../app/session'
import AppDialog from '../app/dialog/AppDialog.vue'
import ConfirmDialog from '../app/dialog/ConfirmDialog.vue'
import { typeIcon } from '../app/icons'
import StationIcon from '../app/StationIcon.vue'
import { notify } from '../app/toast'
import { COLUMNS, MAX_ROWS } from '../station/grid'
import PageHeading from '../workspace/PageHeading.vue'
import { useAdminRead } from '../workspace/context'

const router = useRouter()
// 管理员身份由后台外壳的会话确定；非管理员统一按 403 展示。
const { value: state, pending, error, refresh, clear } = useAdminRead(async (viewer, signal) => {
  const plugins = await loadAdminPlugins(signal)
  return { viewer, plugins }
})
const editing = shallowRef<PluginCatalogEntry>()
const confirmation = shallowRef<PluginCatalogEntry>()
const editName = ref(''), editDescription = ref(''), editStyle = ref('')
const editWidth = ref<number | string>(1), editHeight = ref<number | string>(1)
const busy = ref(false), conflict = ref(false), problem = ref('')
let operation: AbortController | undefined

function clearDraft() {
  editing.value = confirmation.value = undefined
  editName.value = editDescription.value = editStyle.value = ''
  editWidth.value = editHeight.value = 1
}

watch(state, () => {
  operation?.abort()
  operation = undefined
  busy.value = conflict.value = false
  problem.value = ''
  clearDraft()
}, { flush: 'sync' })
watch(error, failure => { if (failure instanceof ApiError && failure.status === 401) void router.replace('/login') })
watchEffect(() => { document.title = `组件库 · ${state.value?.viewer.siteName ?? 'webStation'}` })
onUnmounted(() => { operation?.abort(); clearDraft() })

const locked = computed(() => busy.value)
const listLocked = computed(() => locked.value || !!editing.value || !!confirmation.value || conflict.value)
const listed = computed(() => state.value?.plugins.filter(row => row.listed).length ?? 0)

function styleLabel(entry: PluginCatalogEntry) {
  return entry.template.styles.find(style => style.id === entry.template.defaultStyle)?.label ?? entry.template.defaultStyle
}

function configure(entry: PluginCatalogEntry) {
  if (listLocked.value) return
  const template = entry.template
  editing.value = entry
  editName.value = template.name
  editDescription.value = template.description
  editStyle.value = template.defaultStyle
  editWidth.value = template.defaultSize.w
  editHeight.value = template.defaultSize.h
  problem.value = ''
}

function askDelist(entry: PluginCatalogEntry) {
  if (listLocked.value || !entry.listed) return
  confirmation.value = entry
  problem.value = ''
}

async function run(message: string, save: (username: string, signal: AbortSignal) => Promise<PluginCatalogEntry>) {
  const current = state.value
  if (!current || locked.value || conflict.value) return
  const request = new AbortController()
  operation = request
  busy.value = true
  problem.value = ''
  try {
    const updated = await save(current.viewer.username, request.signal)
    if (request.signal.aborted) return
    notify(message)
    // 写入成功后用返回值替换目录里的一项；state 变化会一并收起弹窗和确认框。
    state.value = { ...current, plugins: current.plugins.map(row => row.template.type === updated.template.type ? updated : row) }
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

function listing(entry: PluginCatalogEntry, listedNow: boolean) {
  // 下架必须来自确认框；重新上架直接生效。
  const confirmed = !listedNow && confirmation.value === entry
  if (!listedNow && !confirmed || listedNow && listLocked.value) return
  void run(listedNow ? '组件已重新上架，原默认设置已恢复使用。' : '组件已下架。已有卡片仍可使用。',
    (username, signal) => savePluginListing(username, entry.template.type, entry.revision, listedNow, confirmed, signal))
}
</script>

<template>
  <PageHeading title="组件库" lead="仅管理随应用发布的组件。默认值只用于新建，下架不影响已有卡片和已发布的访客首页。" />
  <p v-if="pending" class="page-state" role="status">正在载入组件目录…</p>
  <p v-else-if="error instanceof ApiError && error.status === 403" class="page-state" role="alert">仅站点管理员可维护组件库。</p>
  <template v-else-if="state">
    <p v-if="problem && !editing" class="form-error page-error" role="alert">{{ problem }}</p>
    <p v-if="conflict && !editing" class="page-state" role="alert">
      组件目录已在别处修改。
      <button class="button" type="button" :disabled="locked" @click="refresh">重新载入组件目录</button>
    </p>
    <div class="data-stats" aria-label="组件统计">
      <div class="metric">全部插件<strong>{{ state.plugins.length }}</strong></div>
      <div class="metric">已上架<strong>{{ listed }}</strong></div>
      <div class="metric">已下架<strong>{{ state.plugins.length - listed }}</strong></div>
    </div>
    <div class="plugin-grid">
      <article v-for="row in state.plugins" :key="row.template.type" class="panel plugin-card" :aria-labelledby="`plugin-${row.template.type}`">
        <div class="plugin-card-top">
          <div class="plugin-card-identity">
            <span class="plugin-icon" aria-hidden="true"><StationIcon :name="typeIcon(row.template.icon)" /></span>
            <div>
              <h2 :id="`plugin-${row.template.type}`">{{ row.template.name }}</h2>
              <p><code>{{ row.template.type }}</code> · v{{ row.template.releaseVersion }}</p>
            </div>
          </div>
          <span class="pill" :class="{ neutral: !row.listed }">{{ row.listed ? '已上架' : '已下架' }}</span>
        </div>
        <p class="plugin-description">{{ row.template.description }}</p>
        <dl class="plugin-attributes">
          <div><dt>默认尺寸</dt><dd>{{ row.template.defaultSize.w }} × {{ row.template.defaultSize.h }}</dd></div>
          <div><dt>默认样式</dt><dd>{{ styleLabel(row) }}</dd></div>
        </dl>
        <div class="plugin-card-actions">
          <button class="button subtle" type="button" :disabled="listLocked" @click="configure(row)">编辑</button>
          <button v-if="row.listed" class="button danger" type="button" :disabled="listLocked" @click="askDelist(row)">下架</button>
          <button v-else class="button primary" type="button" :disabled="listLocked" @click="listing(row, true)">上架</button>
        </div>
      </article>
    </div>
    <p class="layout-endnote"><StationIcon name="shield" /><span>下架只暂停新增，不会移除已保存的卡片或改变用户的布局。</span></p>

    <AppDialog v-if="editing" :title="`编辑${editing.template.name}`" description="默认值只用于新建卡片，不改变已有卡片。"
      :locked="locked" @close="clearDraft">
      <form id="plugin-form" class="link-form" method="post" @submit.prevent="submit">
        <label class="field">组件名称
          <input id="plugin-name" v-model="editName" required maxlength="128" autocomplete="off" :disabled="locked || conflict" />
        </label>
        <label class="field">组件说明
          <input id="plugin-description" v-model="editDescription" maxlength="400" :disabled="locked || conflict" />
        </label>
        <label class="field">默认样式
          <select id="plugin-style" v-model="editStyle" :disabled="locked || conflict">
            <option v-for="style in editing.template.styles" :key="style.id" :value="style.id">{{ style.label }}</option>
          </select>
        </label>
        <div class="form-pair">
          <label class="field">默认宽度（列）
            <input id="plugin-width" v-model.number="editWidth" type="number" :min="editing.template.minSize.w" :max="COLUMNS" step="1"
              required :disabled="locked || conflict" />
          </label>
          <label class="field">默认高度（行）
            <input id="plugin-height" v-model.number="editHeight" type="number" :min="editing.template.minSize.h" :max="MAX_ROWS" step="1"
              required :disabled="locked || conflict" />
          </label>
        </div>
        <p class="plugin-help">
          最小尺寸 {{ editing.template.minSize.w }} × {{ editing.template.minSize.h }}；标识 {{ editing.template.type }} 和版本只读。
        </p>
        <p v-if="problem" class="form-error" role="alert">{{ problem }}</p>
      </form>
      <template #actions>
        <button v-if="conflict" class="button" type="button" :disabled="locked" @click="refresh">重新载入组件目录</button>
        <button v-else class="button" type="button" :disabled="locked" @click="clearDraft">取消</button>
        <button class="button primary" type="submit" form="plugin-form" :disabled="locked || conflict">保存默认值</button>
      </template>
    </AppDialog>

    <ConfirmDialog v-if="confirmation" title="下架组件"
      :message="`确认下架「${confirmation.template.name}」？下架后不能新建此类卡片，已打开的新增表单也会被拒绝；已有卡片仍可展示、编辑和重新摆放。`"
      confirm-label="确认下架" danger :busy="busy" @confirm="listing(confirmation, false)" @cancel="clearDraft" />
  </template>
  <div v-else-if="error" class="page-state">
    <p role="alert">组件目录暂不可读，请稍后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
</template>
