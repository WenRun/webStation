<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, loadAdminPlugins, savePluginDefaults, saveTemplateListings, type CardAppearance, type PluginCatalogEntry } from '../app/api'
import { announceSessionChange } from '../app/session'
import AppDialog from '../app/dialog/AppDialog.vue'
import ConfirmDialog from '../app/dialog/ConfirmDialog.vue'
import TemplatePreview from '../cards/TemplatePreview.vue'
import { matchesTemplate } from '../cards/catalog'
import { DEFAULT_CITY_IDS, WORLD_CITIES } from '../cards/clockTime'
import CardStyleEditor from '../layout/CardStyleEditor.vue'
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
const confirmation = shallowRef<PluginCatalogEntry[]>()
const query = ref(''), category = ref('')
const selected = ref<string[]>([])
const order = ref(100), recommended = ref(false)
const appearance = ref<CardAppearance>({}), validStyle = ref(true)
const format = ref('24'), unit = ref('C'), cities = ref<string[]>([])
const editName = ref(''), editDescription = ref(''), editStyle = ref('')
const showFormat = computed(() => editing.value?.template.type === 'clock' && ['digital','flip','calendar','aurora'].includes(editStyle.value))
const categories = computed(() => [...new Map(state.value?.plugins.map(({ template: t }) => [t.type, t.category]))])
const filtered = computed(() => (state.value?.plugins ?? [])
  .filter(({ template: t }) => (!category.value || category.value === t.type) && matchesTemplate(t, query.value))
  .sort(({ template: a }, { template: b }) => a.type.localeCompare(b.type) || Number(b.recommended) - Number(a.recommended) || a.sortOrder - b.sortOrder))
const checked = computed(() => filtered.value.filter(row => selected.value.includes(row.template.templateId)))
const toList = computed(() => checked.value.filter(row => !row.listed))
const toDelist = computed(() => checked.value.filter(row => row.listed))
watch([query, category, state], () => { selected.value = [] })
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

function configure(entry: PluginCatalogEntry) {
  if (listLocked.value) return
  const template = entry.template
  editing.value = entry
  order.value = template.sortOrder
  recommended.value = template.recommended
  appearance.value = template.defaultAppearance ?? {}
  validStyle.value = true
  format.value = template.defaultConfig?.format === '12' ? '12' : '24'
  unit.value = template.defaultConfig?.unit === 'F' ? 'F' : 'C'
  cities.value = Array.isArray(template.defaultConfig?.cities) ? [...template.defaultConfig.cities] : [...DEFAULT_CITY_IDS]
  editName.value = template.name
  editDescription.value = template.description
  editStyle.value = template.defaultStyle
  editWidth.value = template.defaultSize.w
  editHeight.value = template.defaultSize.h
  problem.value = ''
}

async function run(message: string, save: (username: string, signal: AbortSignal) => Promise<PluginCatalogEntry[]>) {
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
    const byId = new Map(updated.map(row => [row.template.templateId, row]))
    state.value = { ...current, plugins: current.plugins.map(row => byId.get(row.template.templateId) ?? row) }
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
  if (!validStyle.value || !Number.isInteger(order.value)) { problem.value = '请检查排序值与默认外观。'; return }
  if (editStyle.value === 'world' && !cities.value.length) { problem.value = '请至少选择一个世界城市。'; return }
  const defaultConfig = entry.template.type === 'weather' ? { unit: unit.value } : showFormat.value ? { format: format.value }
    : editStyle.value === 'world' ? { cities: cities.value } : null
  void run('组件默认值已保存。', async (username, signal) => [await savePluginDefaults(username, entry.template.templateId, entry.revision, {
    sortOrder: order.value, recommended: recommended.value, defaultConfig, defaultAppearance: appearance.value,
    name: editName.value, description: editDescription.value, defaultStyle: editStyle.value, defaultWidth: w, defaultHeight: h,
  }, signal)])
}

function listing(rows: PluginCatalogEntry[], listedNow: boolean) {
  if (!rows.length || (listedNow ? listLocked.value : confirmation.value !== rows)) return
  void run(listedNow ? '已上架所选模板。' : '已下架所选模板，已有卡片仍可使用。',
    (username, signal) => saveTemplateListings(username, rows, listedNow, signal))
}
</script>

<template>
  <PageHeading title="组件库" lead="逐款设置新卡默认值。下架后不能新建或切换到该款式，已有卡片和访客首页保持原样。" />
  <p v-if="pending" class="page-state" role="status">正在载入组件目录…</p>
  <p v-else-if="error instanceof ApiError && error.status === 403" class="page-state" role="alert">仅站点管理员可维护组件库。</p>
  <template v-else-if="state">
    <p v-if="problem && !editing" class="form-error page-error" role="alert">{{ problem }}</p>
    <p v-if="conflict && !editing" class="page-state" role="alert">
      组件目录已在别处修改。
      <button class="button" type="button" :disabled="locked" @click="refresh">重新载入组件目录</button>
    </p>
    <div class="data-stats" aria-label="组件统计">
      <div class="metric">全部模板<strong>{{ state.plugins.length }}</strong></div>
      <div class="metric">已上架<strong>{{ listed }}</strong></div>
      <div class="metric">已下架<strong>{{ state.plugins.length - listed }}</strong></div>
    </div>
    <div class="catalog-tools">
      <label class="search"><StationIcon name="search" /><input v-model="query" type="search" aria-label="搜索组件" placeholder="搜索名称、说明或标识" /></label>
      <select v-model="category" aria-label="组件分类">
        <option value="">全部分类</option>
        <option v-for="[id, name] in categories" :key="id" :value="id">{{ name }}</option>
      </select>
      <label><input type="checkbox" :checked="!!filtered.length && checked.length === filtered.length" :disabled="listLocked || !filtered.length"
        @change="selected = checked.length === filtered.length ? [] : filtered.map(row => row.template.templateId)" /> 全选当前结果</label>
      <button class="button" :disabled="listLocked || !toList.length" @click="listing(toList, true)">批量上架 ({{ toList.length }})</button>
      <button class="button danger" :disabled="listLocked || !toDelist.length" @click="confirmation = toDelist">批量下架 ({{ toDelist.length }})</button>
    </div>
    <p v-if="!filtered.length" class="page-state">没有匹配的组件。</p>
    <div class="plugin-grid">
      <article v-for="row in filtered" :key="row.template.templateId" class="panel plugin-card" :aria-label="row.template.name">
        <div class="plugin-card-top">
          <label class="plugin-card-identity">
            <input v-model="selected" type="checkbox" :disabled="listLocked" :value="row.template.templateId" :aria-label="'选择' + row.template.name" />
            {{ row.template.category }} · 排序 {{ row.template.sortOrder }}{{ row.template.recommended ? ' · 推荐' : '' }}
          </label>
          <span class="pill" :class="{ neutral: !row.listed }">{{ row.listed ? '已上架' : '已下架' }}</span>
        </div>
        <TemplatePreview :template="row.template" />
        <div class="plugin-card-identity">
          <div><h2>{{ row.template.name }}</h2><p>{{ row.template.templateId }} · v{{ row.template.releaseVersion }}</p></div>
        </div>
        <p class="plugin-description">{{ row.template.description }}</p>
        <dl class="plugin-attributes">
          <div><dt>默认尺寸</dt><dd>{{ row.template.defaultSize.w }} × {{ row.template.defaultSize.h }}</dd></div>
          <div><dt>最小尺寸</dt><dd>{{ row.template.minSize.w }} × {{ row.template.minSize.h }}</dd></div>
        </dl>
        <div class="plugin-card-actions">
          <button class="button subtle" type="button" :disabled="listLocked" @click="configure(row)">编辑</button>
          <button v-if="row.listed" class="button danger" type="button" :disabled="listLocked" @click="confirmation = [row]">下架</button>
          <button v-else class="button primary" type="button" :disabled="listLocked" @click="listing([row], true)">上架</button>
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
        <label v-if="editing.template.styles.length > 1" class="field">默认样式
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
        <div class="form-pair">
          <label class="field">分类内排序（小值优先）
            <input v-model.number="order" type="number" required min="0" max="9999" step="1" :disabled="locked || conflict" />
          </label>
          <label><input v-model="recommended" type="checkbox" :disabled="locked || conflict" /> 推荐置顶</label>
        </div>
        <label v-if="showFormat" class="field">默认时间格式
          <select v-model="format" :disabled="locked || conflict"><option value="24">24 小时制</option><option value="12">12 小时制</option></select>
        </label>
        <label v-if="editing.template.type === 'weather'" class="field">默认温度单位
          <select v-model="unit" :disabled="locked || conflict"><option value="C">摄氏度</option><option value="F">华氏度</option></select>
        </label>
        <fieldset v-if="editStyle === 'world'" class="card-styles" :disabled="locked || conflict">
          <legend>默认世界城市（按勾选顺序，最多三个）</legend>
          <div class="clock-city-options">
            <label v-for="city in WORLD_CITIES" :key="city.id" class="clock-city-option">
              <input v-model="cities" type="checkbox" :value="city.id" :disabled="cities.length >= 3 && !cities.includes(city.id)" />{{ city.name }}
            </label>
          </div>
        </fieldset>
        <p class="plugin-help">
          最小尺寸 {{ editing.template.minSize.w }} × {{ editing.template.minSize.h }}；标识 {{ editing.template.templateId }} 和版本只读。
        </p>
        <p v-if="problem" class="form-error" role="alert">{{ problem }}</p>
      </form>
      <details class="template-appearance">
        <summary>默认外观</summary>
        <CardStyleEditor :initial="editing.template.defaultAppearance ?? undefined" :disabled="locked || conflict"
          @change="appearance = $event" @validity="validStyle = $event" />
        <button class="button" type="reset" form="inspector-style-form" :disabled="locked || conflict">恢复默认外观</button>
      </details>
      <template #actions>
        <button v-if="conflict" class="button" type="button" :disabled="locked" @click="refresh">重新载入组件目录</button>
        <button v-else class="button" type="button" :disabled="locked" @click="clearDraft">取消</button>
        <button class="button primary" type="submit" form="plugin-form" :disabled="locked || conflict">保存默认值</button>
      </template>
    </AppDialog>

    <ConfirmDialog v-if="confirmation" title="下架组件"
      :message="`确认下架「${confirmation.map(row => row.template.name).join('、')}」？下架后不能新建此类卡片，也不能从其他款式切换到这些模板。已有卡片仍可展示、编辑和重新摆放。`"
      confirm-label="确认下架" danger :busy="busy" @confirm="listing(confirmation, false)" @cancel="clearDraft" />
  </template>
  <div v-else-if="error" class="page-state">
    <p role="alert">组件目录暂不可读，请稍后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
</template>

<style scoped>
.catalog-tools { display:flex; flex-wrap:wrap; gap:10px; align-items:center; margin:16px 0; font-size:13px; }
.catalog-tools .search { flex:1 1 180px; min-width:0; }
.catalog-tools select { width:auto; border:1px solid var(--line); border-radius:8px; padding:8px; color:inherit; background:white; }
.plugin-card-top label { font-size:12px; color:var(--muted); }
.template-appearance summary { padding:12px 0; font-weight:700; cursor:pointer; }
</style>
