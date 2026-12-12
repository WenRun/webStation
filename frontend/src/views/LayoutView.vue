<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import {
  ApiError, loadCardTemplates, loadPersonalLayout, loadSession, savePersonalLayout,
  type CardDraft, type CardTemplate, type GridPosition, type GridRect, type PersonalLayout, type SavedCard,
} from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import CardPublication from '../cards/CardPublication.vue'
import { publicationLabel } from '../cards/publication'
import { cardEditor, cardView } from '../cards/registry'
import { existingPlacementSize, knownTemplates } from '../cards/catalog'
import { changed, compareDraft, draftFrom, saveBody, savedSnapshot, type LayoutDraft } from '../layout/draft'
import { describeRect, firstSlot, placementProblem } from '../layout/geometry'
import { useLayoutDrag } from '../layout/useLayoutDrag'
import { COLUMNS, MAX_ROWS } from '../station/grid'
import StationGrid from '../station/StationGrid.vue'
import StationHeader from '../station/StationHeader.vue'
import StationView from '../station/StationView.vue'

const router = useRouter()
const base = shallowRef<PersonalLayout>()
const draft = shallowRef<LayoutDraft>()
const templates = shallowRef<CardTemplate[]>([])
const seenDefinitions = shallowRef<CardTemplate[]>([])
const latest = shallowRef<PersonalLayout>()
const selectedId = ref('')
const preview = ref(false)
const previewWidth = ref<'current' | 'tablet' | 'phone'>('current')
const form = shallowRef<{ definition: CardTemplate; initial: CardDraft; rect?: GridRect; cardId?: string }>()
const formPublic = ref(false)
const status = ref('')
const failure = ref('')
const revisionConflict = ref(false)
const busy = ref(false)
const verifying = ref(false)
const identityRetry = ref(false)
const viewport = ref<HTMLElement>()
const grid = ref<InstanceType<typeof StationGrid>>()
const libraryQuery = ref('')
const libraryLimit = ref(16)
let operation: AbortController | undefined
let identityProbe: AbortController | undefined
let tempId = 0

const maxRows = computed(() => base.value?.maxRows ?? MAX_ROWS)
const currentGrid = computed(() => ({ columns: 24 as const, items: draft.value?.items ?? [] }))
const dirty = computed(() => !!base.value && !!draft.value && changed(base.value, draft.value))
const selectedPosition = computed(() => draft.value?.items.find(item => item.cardId === selectedId.value))
const selected = computed(() => draft.value?.cards.find(card => card.id === selectedId.value))
const savedPublication = computed(() => {
  const card = base.value?.cards.find(card => card.id === selectedId.value)
  return publicationLabel(card?.isPublic ?? false, !!base.value?.layout.items.some(item => item.cardId === selectedId.value))
})
const coordinates = reactive<{ [Key in keyof GridRect]: number | string }>({ x: '', y: '', w: '', h: '' })
const coordinateFields = [
  { key: 'x', label: '起始列' }, { key: 'y', label: '起始行' }, { key: 'w', label: '宽度（列）' }, { key: 'h', label: '高度（行）' },
] as const
const geometryDirty = computed(() => {
  const p = selectedPosition.value
  return !!p && (coordinates.x !== p.x + 1 || coordinates.y !== p.y + 1 || coordinates.w !== p.w || coordinates.h !== p.h)
})
const pendingLocalInput = computed(() => !!form.value || geometryDirty.value)
const guard = computed(() => dirty.value || pendingLocalInput.value || busy.value)
const editor = computed(() => form.value && cardEditor(form.value.definition.type))
const definitions = computed(() => knownTemplates(templates.value, seenDefinitions.value, base.value?.installed ?? [], latest.value?.installed ?? []))
const review = computed(() => base.value && draft.value && latest.value
  ? compareDraft(base.value, draft.value, latest.value, definitions.value) : undefined)

function definition(type: string) { return definitions.value.find(template => template.type === type) }
function existingSize(card: SavedCard, template: CardTemplate) {
  return existingPlacementSize(base.value?.layout.items.find(item => item.cardId === card.id),
    base.value?.installed?.find(item => item.type === card.type), template)
}
function useCatalog(listed: CardTemplate[]) {
  // 新建入口跟随目录，但保存前的草稿仍认识原先的代码定义，可手动移除已下架的新卡。
  seenDefinitions.value = knownTemplates(listed, seenDefinitions.value)
  templates.value = listed
}
const available = computed(() => {
  const placed = new Set(currentGrid.value.items.map(item => item.cardId))
  const q = libraryQuery.value.trim().toLocaleLowerCase()
  return (draft.value?.cards ?? []).filter(card => !placed.has(card.id) && card.title.toLocaleLowerCase().includes(q))
    .sort((a, b) => a.title.localeCompare(b.title, 'zh-CN'))
})
const rows = computed(() => Math.min(maxRows.value, Math.max(10, ...currentGrid.value.items.map(p => p.y + p.h + 2))))
const drag = useLayoutDrag(() => grid.value?.element, () => viewport.value, () => currentGrid.value.items,
  () => maxRows.value, reportFailure)
const { ghost } = drag

function clearPrivate() {
  // 离开、跨页换号或退出时释放草稿、输入及异步操作；从不把这些资料写入浏览器存储。
  operation?.abort()
  identityProbe?.abort()
  operation = identityProbe = undefined
  drag.cancel()
  base.value = draft.value = latest.value = form.value = undefined
  templates.value = []
  seenDefinitions.value = []
  selectedId.value = ''
  preview.value = formPublic.value = false
  busy.value = verifying.value = identityRetry.value = revisionConflict.value = false
  failure.value = status.value = libraryQuery.value = ''
  libraryLimit.value = 16
}

const { value: loaded, pending, error, refresh, clear } = useSessionRead(async signal => {
  const [snapshot, library] = await Promise.all([loadPersonalLayout(signal), loadCardTemplates(signal)])
  return { snapshot, library }
}, { onInvalidate: clearPrivate, onForeground: () => { void verifyIdentity() } })

watch(loaded, value => {
  if (!value) return
  useCatalog(value.library)
  adopt(value.snapshot, draftFrom(value.snapshot))
})
watch(error, failure => { if (failure instanceof ApiError && failure.status === 401) expireSession() })
watch(selectedPosition, resetCoordinates)
watch(libraryQuery, () => { libraryLimit.value = 16 })
watch([preview, () => base.value?.siteName], ([active, name]) => { document.title = `${active ? '首页草稿预览' : '布局配置'} · ${name ?? 'webStation'}` }, { immediate: true })

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clearPrivate()
  clear()
  announceSessionChange(false)
  await router.replace('/')
})
const locked = computed(() => busy.value || verifying.value || identityRetry.value || signingOut.value)
const boardBlocked = computed(() => locked.value || pendingLocalInput.value)

function expireSession() {
  clearPrivate()
  clear()
  void router.replace('/login')
}

async function verifyIdentity() {
  const who = base.value?.viewer.username
  if (!who) { if (!pending.value) void refresh(); return }
  identityProbe?.abort()
  const controller = new AbortController()
  identityProbe = controller
  verifying.value = true
  try {
    const viewer = await loadSession(controller.signal)
    if (controller.signal.aborted) return
    if (viewer.username !== who) {
      clearPrivate()
      void refresh()
    } else {
      // 同账号复查只同步已保存头像，不覆盖编辑中的布局草稿。
      if (base.value) base.value = { ...base.value, viewer: { ...base.value.viewer, avatarUrl: viewer.avatarUrl } }
      const listed = await loadCardTemplates(controller.signal)
      if (controller.signal.aborted) return
      useCatalog(listed)
      identityRetry.value = false
    }
  } catch (error) {
    if (controller.signal.aborted) return
    if (error instanceof ApiError && error.status === 401) expireSession()
    else identityRetry.value = true
  } finally {
    if (identityProbe === controller) { identityProbe = undefined; verifying.value = false }
  }
}

function shouldLeave() { return !guard.value || window.confirm('布局有未保存的修改，确定离开并丢弃本页草稿吗？') }
function unload(event: BeforeUnloadEvent) { if (guard.value) { event.preventDefault(); event.returnValue = '' } }
function requestLogout() { if (!locked.value && shouldLeave()) void signOut() }
onBeforeRouteLeave(shouldLeave)
watch(guard, enabled => enabled ? window.addEventListener('beforeunload', unload) : window.removeEventListener('beforeunload', unload))
onUnmounted(() => { window.removeEventListener('beforeunload', unload); clearPrivate() })

function reportFailure(message: string) { status.value = ''; failure.value = message }
function reportStatus(message: string) { failure.value = ''; status.value = message }

function adopt(snapshot: PersonalLayout, next: LayoutDraft) {
  base.value = snapshot
  draft.value = next
  latest.value = undefined
  revisionConflict.value = false
  if (!next.items.some(item => item.cardId === selectedId.value)) selectedId.value = ''
  resetCoordinates()
}

function resetCoordinates() {
  const p = selectedPosition.value
  Object.assign(coordinates, p ? { x: p.x + 1, y: p.y + 1, w: p.w, h: p.h } : { x: '', y: '', w: '', h: '' })
}

function select(cardId: string) { if (!boardBlocked.value) selectedId.value = cardId }

function slotFor(template: CardTemplate, proposed?: GridRect, except?: string, size = template.defaultSize) {
  const rect = proposed ?? firstSlot(size, currentGrid.value.items, maxRows.value)
  const issue = rect ? placementProblem(rect, template.minSize, currentGrid.value.items, except, maxRows.value) : '没有可用空位。'
  if (issue) { reportFailure(issue); return undefined }
  return rect
}

function place(card: SavedCard, proposed?: GridRect) {
  const template = definition(card.type)
  if (!draft.value || boardBlocked.value || !template || draft.value.items.some(item => item.cardId === card.id)) return
  const rect = slotFor(template, proposed, undefined, existingSize(card, template))
  if (!rect) return
  draft.value = { ...draft.value, items: [...draft.value.items, { ...rect, cardId: card.id }] }
  selectedId.value = card.id
  reportStatus('已放入草稿。可在卡片属性中调整位置和尺寸。')
}

function openNew(template: CardTemplate, proposed?: GridRect) {
  if (!draft.value || boardBlocked.value || !cardEditor(template.type)
      || !templates.value.some(entry => entry.type === template.type)) return
  if (draft.value.cards.length >= 1000) { reportFailure('已达 1000 张卡片上限。'); return }
  const rect = slotFor(template, proposed)
  if (rect) {
    formPublic.value = false
    form.value = { definition: template, rect, initial: { title: '', style: template.defaultStyle, config: {} } }
    reportStatus('')
  }
}

function openEdit() {
  const card = selected.value
  const template = card && definition(card.type)
  if (boardBlocked.value || !card || !template || !cardEditor(template.type)) return
  if (card.configVersion !== template.configVersion) { reportFailure('当前组件版本不能编辑这张卡片。'); return }
  formPublic.value = card.isPublic
  form.value = { definition: template, cardId: card.id, initial: card }
  reportStatus('')
}

function applyDetails(details: CardDraft) {
  const active = form.value, current = draft.value
  if (!active || !current || locked.value) return
  if (!active.cardId && !templates.value.some(template => template.type === active.definition.type)) {
    reportFailure('该组件已不在新增目录中，请取消新建表单。')
    return
  }
  if (active.cardId) {
    draft.value = { ...current, cards: current.cards.map(card => card.id === active.cardId
      ? { ...card, ...details, isPublic: base.value?.canPublish ? formPublic.value : card.isPublic } : card) }
  } else if (active.rect) {
    const rect = slotFor(active.definition, active.rect)
    if (!rect) return
    const id = `tmp-${++tempId}`
    draft.value = { items: [...current.items, { ...rect, cardId: id }], cards: [...current.cards,
      { id, ...details, type: active.definition.type, configVersion: active.definition.configVersion, isPublic: base.value?.canPublish === true && formPublic.value }] }
    selectedId.value = id
  }
  form.value = undefined
  reportStatus('资料已应用到草稿，尚未保存到首页。')
}

function setDraftPublication(value: boolean) {
  const current = draft.value, id = selectedId.value
  if (!current || !base.value?.canPublish || boardBlocked.value || !selectedPosition.value) return
  // 属性区只修改草稿。访客页不读此处状态，仍以一次完整布局保存为准。
  draft.value = { ...current, cards: current.cards.map(card => card.id === id ? { ...card, isPublic: value } : card) }
  reportStatus('公开设置已应用到草稿，保存布局后生效。')
}

function moveCard(id: string, rect: GridRect) {
  const current = draft.value
  const card = current?.cards.find(card => card.id === id)
  const template = card && definition(card.type)
  if (!current || !template || locked.value || !slotFor(template, rect, id)) return
  draft.value = { ...current, items: current.items.map(item => item.cardId === id ? { ...rect, cardId: id } : item) }
  selectedId.value = id
  reportStatus('位置和尺寸已应用到草稿。')
}

function applyCoordinates() {
  const { x, y, w, h } = coordinates
  if ([x, y, w, h].some(value => typeof value !== 'number' || !Number.isSafeInteger(value))) {
    reportFailure('起始列、行、宽和高都必须填写整数。')
    return
  }
  moveCard(selectedId.value, { x: Number(x) - 1, y: Number(y) - 1, w: Number(w), h: Number(h) })
}

function removeFromLayout() {
  const current = draft.value, id = selectedId.value
  if (!current || !id || boardBlocked.value) return
  const persisted = base.value?.cards.some(card => card.id === id)
  draft.value = { items: current.items.filter(item => item.cardId !== id),
    cards: persisted ? current.cards : current.cards.filter(card => card.id !== id) }
  selectedId.value = ''
  reportStatus(persisted ? '已从草稿移出，资料仍可重新放置。' : '已移除未保存的新卡片。')
}

function dragFrom(event: PointerEvent, template: CardTemplate, drop: (rect: GridRect) => void, size = template.defaultSize) {
  if (!boardBlocked.value) drag.start(event, { kind: 'add', rect: { x: 0, y: 0, ...size }, minimum: template.minSize, drop })
}

function dragPlaced(event: PointerEvent, item: GridPosition, card: SavedCard, kind: 'move' | 'resize') {
  const template = definition(card.type)
  if (boardBlocked.value || !template) return
  select(item.cardId)
  drag.start(event, { kind, rect: item, currentId: item.cardId, minimum: template.minSize, drop: rect => moveCard(item.cardId, rect) })
}

function resetDraft() {
  if (!base.value || locked.value || !shouldLeave()) return
  form.value = undefined
  // 已知有更新时不解除修订冲突，仍需检查最新版本后才可继续保存。
  draft.value = draftFrom(base.value)
  selectedId.value = ''
  reportStatus('已还原为本页加载时保存的布局。')
}

function openPreview() {
  if (!boardBlocked.value) { drag.cancel(); previewWidth.value = 'current'; preview.value = true; window.scrollTo(0, 0) }
}

async function run(job: (signal: AbortSignal) => Promise<void>) {
  if (locked.value) return
  const controller = new AbortController()
  operation = controller
  busy.value = true
  failure.value = status.value = ''
  try {
    await job(controller.signal)
  } catch (error) {
    if (controller.signal.aborted) return
    const problem = error instanceof ApiError ? error : undefined
    if (problem?.status === 401) { expireSession(); return }
    if (problem?.code === 'PLUGIN_NOT_LISTED') {
      reportFailure('草稿包含已下架的新卡片。请移出这些新卡后再保存，已有卡片不受影响。')
      try {
        const listed = await loadCardTemplates(controller.signal)
        if (!controller.signal.aborted) useCatalog(listed)
      } catch {
        if (!controller.signal.aborted) useCatalog([])
      }
    } else if (problem?.code === 'PUBLISHING_FORBIDDEN') {
      revisionConflict.value = true
      latest.value = undefined
      reportFailure('此工作区的发布权限已变更，本次未保存。请检查最新版本。')
    } else if (problem?.code === 'REVISION_CONFLICT' || problem?.code === 'CARD_NOT_FOUND') {
      revisionConflict.value = true
      latest.value = undefined
      reportFailure('工作区已在别处更新，本次未覆盖任何资料。草稿仍在，请检查最新版本。')
    } else {
      const messages: Record<string, string> = {
        GRID_OVERLAP: '卡片位置有重叠。请调整后重试，草稿仍在。',
        GRID_BOUNDS: '卡片越出画布。请调整后重试，草稿仍在。',
        CARD_COUNT_LIMIT: '超过 1000 张卡片限额，草稿仍在。',
        CARD_DATA_LIMIT: '超过工作区 2 MiB 资料限额，草稿仍在。',
        INVALID_CARD_URL: '链接地址不符合要求，草稿仍在。',
      }
      reportFailure((problem?.code && messages[problem.code]) || '暂时无法确认操作结果。草稿仍在，可检查最新版本或重试。')
      if (problem?.status === 403) void verifyIdentity()
    }
  } finally {
    if (operation === controller) { operation = undefined; busy.value = false }
  }
}

function save() {
  const before = base.value, current = draft.value
  if (!before || !current || !dirty.value || boardBlocked.value || revisionConflict.value) return
  drag.cancel()
  void run(async signal => {
    const result = await savePersonalLayout(before.viewer.username, saveBody(before, current), signal)
    if (signal.aborted) return
    if (Object.hasOwn(result.newCardIds, selectedId.value)) selectedId.value = result.newCardIds[selectedId.value]!
    const snapshot = savedSnapshot(before, current, result)
    adopt(snapshot, draftFrom(snapshot))
    reportStatus('布局已保存到个人首页。')
  })
}

function checkLatest() {
  const before = base.value
  if (!before || boardBlocked.value) return
  void run(async signal => {
    const version = await loadPersonalLayout(signal)
    if (signal.aborted) return
    if (version.viewer.username !== before.viewer.username) { clearPrivate(); void refresh(); return }
    latest.value = version
    revisionConflict.value = version.revision !== before.revision || version.canPublish !== before.canPublish
    reportStatus('已读取最新版本，尚未改动你的草稿。')
  })
}

function acceptLatest(merge: boolean) {
  if (!latest.value || boardBlocked.value) return
  const next = merge ? review.value?.merged : draftFrom(latest.value)
  if (!next || (!merge && !shouldLeave())) return
  adopt(latest.value, next)
  reportStatus(merge ? '已合并互不冲突的修改，请预览并重新保存。' : '已载入最新保存的布局。')
}
</script>

<template>
  <div v-if="verifying || identityRetry" class="page-width identity-check">
    <p v-if="verifying" role="status">正在验证当前账号…</p>
    <template v-else><p role="alert">暂时无法确认当前账号，草稿尚未丢弃。</p><button class="outline-link" @click="verifyIdentity">重新验证会话</button></template>
  </div>
  <div v-show="!verifying && !identityRetry">
    <template v-if="preview && base && draft">
      <div class="preview-shell" :data-width="previewWidth">
        <StationView :site-name="base.siteName" :viewer="base.viewer" :appearance="base.appearance" :pending="false" :layout="currentGrid" :cards="draft.cards"
          :lan-origins="base.lanOrigins" :can-publish="base.canPublish" :signing-out="locked" @logout="requestLogout" />
      </div>
      <nav class="preview-tools" aria-label="首页草稿预览控制">
        <strong>个人草稿预览</strong>
        <label for="preview-width">预览宽度</label>
        <select id="preview-width" v-model="previewWidth"><option value="current">当前窗口</option><option value="tablet">平板</option><option value="phone">手机</option></select>
        <button class="outline-link" type="button" @click="preview = false">返回编辑</button>
      </nav>
    </template>
    <div v-else class="page-width layout-page">
      <StationHeader :name="base?.siteName ?? 'webStation'" :viewer="base?.viewer" :signing-out="locked" :can-publish="base?.canPublish" navigation @logout="requestLogout" />
      <main id="main-content" tabindex="-1" :aria-busy="pending || busy">
        <h1>布局配置</h1>
        <p v-if="pending" role="status">正在加载个人布局…</p>
        <template v-else-if="base && draft">
          <p class="layout-intro">这是你的 24 列画布。修改先进入草稿，只有保存后才会出现在个人首页。</p>
          <div class="toolbar" aria-label="布局操作">
            <button class="outline-link primary" type="button" :disabled="!dirty || boardBlocked || revisionConflict" @click="save">保存到首页</button>
            <button class="outline-link" type="button" :disabled="boardBlocked" @click="openPreview">预览首页</button>
            <button class="outline-link" type="button" :disabled="locked || !(dirty || pendingLocalInput)" @click="resetDraft">还原草稿</button>
            <button class="outline-link" type="button" :disabled="boardBlocked" @click="checkLatest">检查最新版本</button>
            <RouterLink v-if="base.canPublish" class="outline-link" to="/?view=public" target="_blank" rel="noopener">查看访客页</RouterLink>
            <span>{{ pendingLocalInput ? '请先应用或取消当前表单' : dirty ? '有未保存的修改' : '已保存' }}</span>
          </div>
          <p v-if="status" role="status" class="layout-feedback">{{ status }}</p>
          <p v-if="failure" role="alert" class="form-error layout-feedback">{{ failure }}</p>
          <p v-if="signOutFailed" role="alert">暂时无法退出，请重试。</p>
          <section v-if="review && latest" class="panel review-panel" aria-labelledby="review-heading">
            <h2 id="review-heading">最新版本对照</h2>
            <p>本页基准：{{ base.revision }}；当前已保存：{{ latest.revision }}。</p>
            <p v-if="!review.differences.length">从本页基准起没有卡片资料或位置差异。</p>
            <ul v-else><li v-for="entry in review.differences" :key="entry.id">{{ entry.title }}：{{ entry.note }}</li></ul>
            <p v-for="message in review.conflicts" :key="message" class="form-error">{{ message }}</p>
            <div class="toolbar">
              <button class="outline-link" type="button" :disabled="boardBlocked || !review.merged" @click="acceptLatest(true)">合并无冲突的修改</button>
              <button class="outline-link" type="button" :disabled="boardBlocked" @click="acceptLatest(false)">丢弃草稿并载入最新</button>
            </div>
          </section>
          <div class="layout-editor">
            <section class="panel library" aria-labelledby="library-heading">
              <h2 id="library-heading">组件库</h2>
              <p v-if="!templates.length">暂无可添加的组件。</p>
              <ul class="library-list">
                <li v-for="template in templates" :key="template.type">
                  <span v-if="cardEditor(template.type)" class="palette-grip" aria-hidden="true"
                    @pointerdown="dragFrom($event, template, rect => openNew(template, rect))">⠿</span>
                  <span><strong>{{ template.name }}</strong><small>{{ template.defaultSize.w }} × {{ template.defaultSize.h }}</small></span>
                  <button class="outline-link mini" type="button" :aria-label="`新建${template.name}卡`"
                    :disabled="boardBlocked || !cardEditor(template.type)" @click="openNew(template)">＋</button>
                </li>
              </ul>
              <h3>未放置卡片</h3>
              <label class="sr-only" for="find-unplaced">按名称查找未放置卡片</label>
              <input id="find-unplaced" v-model="libraryQuery" placeholder="按名称查找" maxlength="128" autocomplete="off" />
              <p v-if="available.length === 0">没有符合条件的卡片。</p>
              <ul v-else class="library-list">
                <li v-for="card in available.slice(0, libraryLimit)" :key="card.id">
                  <span class="palette-grip" aria-hidden="true"
                    @pointerdown="definition(card.type) && dragFrom($event, definition(card.type)!, rect => place(card, rect), existingSize(card, definition(card.type)!))">⠿</span>
                  <span>{{ card.title }}</span>
                  <button class="outline-link mini" type="button" :aria-label="`放置 ${card.title}`"
                    :disabled="boardBlocked || !definition(card.type)" @click="place(card)">＋</button>
                </li>
              </ul>
              <button v-if="available.length > libraryLimit" class="outline-link" type="button" @click="libraryLimit += 16">显示更多</button>
            </section>
            <section class="panel board-panel" aria-labelledby="board-heading">
              <h2 id="board-heading">24 列画布</h2>
              <p id="board-help">可在画布内滚动。拖手柄移动、拖右下角缩放，也可点「＋」后用<a href="#position-heading">卡片属性</a>精确调整。</p>
              <div ref="viewport" class="board-scroll" role="region" aria-label="可滚动的 24 列画布" aria-describedby="board-help" tabindex="0">
                <div class="board-content">
                  <div class="ruler" aria-hidden="true"><span v-for="column in COLUMNS" :key="column">{{ column }}</span></div>
                  <StationGrid ref="grid" :layout="currentGrid" :cards="draft.cards" :rows="rows" :candidate="ghost" label="编辑网格" canvas>
                    <template #controls="{ item, card }">
                      <div class="tile-controls" :class="{ selected: selectedId === item.cardId }">
                        <button class="pick-tile" type="button" :aria-label="`选择 ${card.title}`" :aria-pressed="selectedId === item.cardId"
                          :disabled="boardBlocked" @click="select(item.cardId)" />
                        <span class="tile-grip" aria-hidden="true" @pointerdown="dragPlaced($event, item, card as SavedCard, 'move')">⠿</span>
                        <span class="tile-resize" aria-hidden="true" @pointerdown="dragPlaced($event, item, card as SavedCard, 'resize')">◢</span>
                      </div>
                    </template>
                  </StationGrid>
                </div>
              </div>
            </section>
            <section class="panel position-panel" aria-labelledby="position-heading">
              <h2 id="position-heading" tabindex="-1">卡片属性</h2>
              <p v-if="!selected || !selectedPosition">在画布上选择一张卡片。</p>
              <template v-else>
                <h3>{{ selected.title }}</h3>
                <p class="coordinate-summary">{{ describeRect(selectedPosition) }}</p>
                <form class="coordinates" novalidate @submit.prevent="applyCoordinates">
                  <label v-for="field in coordinateFields" :key="field.key" :for="`pos-${field.key}`">{{ field.label }}
                    <input :id="`pos-${field.key}`" v-model.number="coordinates[field.key]" type="number" step="1" min="1"
                      :max="field.key === 'x' || field.key === 'w' ? COLUMNS : maxRows" :disabled="locked || !!form" />
                  </label>
                  <div class="toolbar coordinate-actions">
                    <button class="outline-link" type="submit" :disabled="locked || !!form || !geometryDirty">应用位置和尺寸</button>
                    <button v-if="geometryDirty" class="outline-link" type="button" :disabled="locked" @click="resetCoordinates">取消坐标修改</button>
                  </div>
                </form>
                <template v-if="base.canPublish">
                  <p class="coordinate-summary">已保存状态：{{ savedPublication }}</p>
                  <CardPublication :model-value="selected.isPublic" :disabled="boardBlocked" draft @update:model-value="setDraftPublication" />
                </template>
                <div class="toolbar detail-actions">
                  <button class="outline-link" type="button" :disabled="boardBlocked || !cardEditor(selected.type)" @click="openEdit">修改卡片资料</button>
                  <button class="outline-link" type="button" :disabled="boardBlocked" @click="removeFromLayout">移出布局</button>
                </div>
              </template>
            </section>
          </div>
          <section v-if="form && editor" class="panel details-panel" aria-labelledby="details-heading">
            <h2 id="details-heading">{{ form.cardId ? '编辑卡片资料' : '新建' + form.definition.name + '卡' }}</h2>
            <p>资料和位置一起保存。现在只将改动应用到草稿。</p>
            <component :is="editor" :definition="form.definition" :initial="form.initial" :preview="cardView(form.definition.type)"
              :disabled="locked" :stale="false" submit-label="应用到草稿" @save="applyDetails">
              <template v-if="base.canPublish" #platform-options>
                <CardPublication v-model="formPublic" :disabled="locked" draft />
              </template>
            </component>
            <button class="outline-link" type="button" :disabled="locked" @click="form = undefined">取消表单</button>
          </section>
        </template>
        <template v-else-if="error && !(error instanceof ApiError && error.status === 401)">
          <p role="alert">暂时无法读取布局。</p><button class="outline-link" type="button" @click="refresh">重试</button>
        </template>
        <p class="toolbar footer-links"><RouterLink to="/workspace">返回个人后台</RouterLink><RouterLink to="/">打开已保存首页</RouterLink></p>
      </main>
    </div>
  </div>
</template>

<style scoped>
.layout-page h1 { margin: 0 0 8px; }
.layout-page h2 { margin: 0 0 10px; font-size: 1.15rem; }
.layout-page h3 { margin-block: 12px 7px; font-size: 1rem; }
.layout-intro, .coordinate-summary, #board-help { color: #45536a; line-height: 1.55; }
.toolbar, .preview-tools { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.primary:not(:disabled) { background: var(--accent); color: #fff; border-color: var(--accent); }
.layout-page button:disabled { opacity: .6; }
.layout-feedback { margin-block: 12px; overflow-wrap: anywhere; }
.layout-editor { display: grid; grid-template-columns: minmax(0, 1fr); gap: 12px; margin-top: 16px; align-items: start; }
.panel { min-width: 0; border: 1px solid var(--border); border-radius: 12px; padding: 12px; background: #fff; overflow-wrap: anywhere; }
@media (min-width: 1200px) {
  .layout-editor { grid-template-columns: minmax(160px, .95fr) minmax(0, 4fr) minmax(200px, 1fr); }
}
.library-list { list-style: none; padding: 0; }
.library-list li { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; gap: 7px; align-items: center;
  border-bottom: 1px solid var(--border); padding: 6px 0; }
.library-list small { display: block; color: #45536a; }
.library-list .mini { padding-inline: 9px; min-height: 36px; }
input, select { font: inherit; width: 100%; min-height: 38px; border: 1px solid var(--border); border-radius: 7px; padding: 5px 7px; }
.palette-grip, .tile-grip { cursor: grab; user-select: none; }
.palette-grip { padding: 5px 2px; color: #45536a; }
.board-scroll { overflow: auto; max-height: min(62vh, 520px); border: 1px solid #c5d0e0; border-radius: 8px; overscroll-behavior: contain; }
.board-content { min-width: 744px; background: #f2f6fc; }
.ruler { position: sticky; top: 0; z-index: 5; background: #eaf0fa; display: grid; grid-template-columns: repeat(24, minmax(0, 1fr));
  gap: 8px; padding-block: 5px; color: #304866; text-align: center; font-size: .75rem; }
.tile-controls { position: absolute; inset: 0; border-radius: 12px; pointer-events: none; }
.tile-controls.selected { box-shadow: inset 0 0 0 2px var(--accent); }
.pick-tile { position: absolute; inset: 0; width: 100%; background: none; border: 0; border-radius: inherit; pointer-events: auto; cursor: pointer; }
.pick-tile:focus-visible { outline-offset: -3px; }
.tile-grip, .tile-resize { position: absolute; display: grid; place-items: center; height: 23px; width: 23px; border-radius: 6px;
  background: #fff; color: #304866; pointer-events: auto; border: 1px solid #c6d0df; }
.tile-grip { inset: 2px auto auto 2px; }
.tile-resize { inset: auto 2px 2px auto; cursor: nwse-resize; user-select: none; }
.coordinates { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
.coordinates label { display: grid; gap: 4px; }
.coordinate-actions { grid-column: 1 / -1; }
.detail-actions { margin-top: 8px; }
.details-panel, .review-panel { margin-top: 12px; }
.details-panel > button { margin-top: 10px; }
.review-panel ul { max-height: 220px; overflow: auto; }
.footer-links { margin-block: 18px; gap: 14px; }
.preview-shell { margin-inline: auto; }
.preview-shell[data-width='tablet'] { max-width: 900px; }
.preview-shell[data-width='phone'] { max-width: 420px; }
.preview-tools { position: fixed; z-index: 6; inset: auto 12px 12px auto; max-width: calc(100% - 24px); padding: 10px;
  border: 1px solid var(--border); border-radius: 12px; background: #fff; box-shadow: 0 3px 18px #19223122; }
.preview-tools select { width: auto; }
</style>
