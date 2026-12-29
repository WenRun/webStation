<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, shallowRef, watch } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import {
  ApiError, loadCardTemplates, loadPersonalLayout, loadSession, savePersonalLayout,
  type CardDraft, type CardTemplate, type GridPosition, type GridRect, type PersonalLayout, type SavedCard, type StationAppearance,
} from '../app/api'
import { useSessionRead } from '../app/session'
import AppDialog from '../app/dialog/AppDialog.vue'
import ConfirmDialog from '../app/dialog/ConfirmDialog.vue'
import StationIcon from '../app/StationIcon.vue'
import { typeIcon } from '../app/icons'
import { notify } from '../app/toast'
import CardPublication from '../cards/CardPublication.vue'
import { publicationLabel } from '../cards/publication'
import { cardEditor, cardView } from '../cards/registry'
import { existingPlacementSize, knownTemplates } from '../cards/catalog'
import { changed, compareDraft, draftFrom, saveBody, savedSnapshot, type LayoutDraft } from '../layout/draft'
import { firstSlot, placementProblem } from '../layout/geometry'
import { fitScale, homeGap, homeRow, virtualShellWidth } from '../layout/canvasScale'
import { useLayoutDrag } from '../layout/useLayoutDrag'
import { COLUMNS, MAX_ROWS } from '../station/grid'
import { initialBackgroundIndex } from '../station/background'
import { safeAssetUrl } from '../station/assetUrls'
import { effectiveNetwork, readNetworkPreference, type Latency, type NetworkStatus } from '../station/network'
import StationGrid from '../station/StationGrid.vue'
import StationHeader from '../station/StationHeader.vue'
import StationView from '../station/StationView.vue'
import PageHeading from '../workspace/PageHeading.vue'
import AppearanceEditor from '../workspace/AppearanceEditor.vue'
import { injectWorkspace } from '../workspace/context'

const router = useRouter()
// 发布权限回填给后台外壳，顶栏据此显示「查看访客页」。
const { canPublish } = injectWorkspace()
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
const formProblem = ref('')
// 保存、检查版本等请求的失败原因留在页面里直到下一次操作；拖放等瞬时反馈走右下角提示。
const failure = ref('')
const revisionConflict = ref(false)
const confirming = ref<'reset' | 'discard'>()
const siteConfigOpen = ref(false)
const siteEditor = ref<InstanceType<typeof AppearanceEditor>>()
const busy = ref(false)
const verifying = ref(false)
const identityRetry = ref(false)
const viewport = ref<HTMLElement>()
const grid = ref<InstanceType<typeof StationGrid>>()
// 首页预览的进出按钮：浮层盖住整个页面，打开时把焦点移进去，关闭后还给「预览首页」。
const previewOpen = ref<HTMLButtonElement>()
const previewClose = ref<HTMLButtonElement>()
const libraryQuery = ref('')
const libraryLimit = ref(16)
let operation: AbortController | undefined
let identityProbe: AbortController | undefined
let boardObserver: ResizeObserver | undefined
let tempId = 0

const maxRows = computed(() => base.value?.maxRows ?? MAX_ROWS)
const currentGrid = computed(() => ({ columns: 24 as const, items: draft.value?.items ?? [] }))
const dirty = computed(() => !!base.value && !!draft.value && changed(base.value, draft.value))
const selectedPosition = computed(() => draft.value?.items.find(item => item.cardId === selectedId.value))
const selected = computed(() => draft.value?.cards.find(card => card.id === selectedId.value))
const selectedStyle = computed(() => {
  const card = selected.value
  return card && definition(card.type)?.styles.find(style => style.id === card.style)?.label || card?.style || ''
})
const savedPublication = computed(() => {
  const card = base.value?.cards.find(card => card.id === selectedId.value)
  return publicationLabel(card?.isPublic ?? false, !!base.value?.layout.items.some(item => item.cardId === selectedId.value))
})
const coordinates = reactive<{ [Key in keyof GridRect]: number | string }>({ x: '', y: '', w: '', h: '' })
const coordinateFields = [
  { key: 'x', label: '起始列' }, { key: 'y', label: '起始行' }, { key: 'w', label: '宽 · 列数' }, { key: 'h', label: '高 · 行数' },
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
// 画布高度跟随已放置的卡片：至少 5 行，末尾留 1 行空位，上限是服务端给的最大行数。
const rows = computed(() => Math.min(maxRows.value, Math.max(5, ...currentGrid.value.items.map(p => p.y + p.h + 1))))
// 画布近真实渲染：内容按「当前窗口下首页的桌面宽度」排版（layout/canvasScale），再整体缩小适配板面。
// shellWidth 是窗口宽度（钳到首页桌面档），boardWidth 是板面可用内容宽；两者量到之前按 1:1 渲染。
const shellWidth = ref(0)
const boardWidth = ref(0)
// 缩放按虚拟外壳全宽（含首页两侧留白）折算，保证整个复刻页面完整显示、不需要横向滚动。
const boardScale = computed(() => fitScale(boardWidth.value, virtualShellWidth(shellWidth.value)))
const boardVars = computed(() => {
  const shell = virtualShellWidth(shellWidth.value)
  return {
    '--board-vw': `${shell}px`,
    '--board-scale': boardScale.value.toFixed(4),
    '--board-row': `${homeRow(shell).toFixed(3)}px`,
    '--board-gap-h': `${homeGap(shell).toFixed(3)}px`,
    '--canvas-rows': rows.value,
  }
})
const drag = useLayoutDrag(() => grid.value?.element, () => viewport.value, () => currentGrid.value.items,
  () => maxRows.value, reportFailure, () => boardScale.value)
const { ghost } = drag
// 拖动组件或调整尺寸时才显示虚线格子，平时画布与首页一致（首页没有格子）。
const boardDragging = computed(() => !!ghost.value || !!drag.held.value)
// 内容区背景还原首页：按首页同一逻辑选当前背景图（固定取固定图，轮换/随机取初始一张），叠首页同款蒙版与内置渐变。
const boardBackground = computed(() => {
  const background = base.value?.appearance?.background
  if (!background?.images.length) return undefined
  const url = safeAssetUrl(background.images[initialBackgroundIndex(background)]?.url)
  return url
    ? `linear-gradient(#f0f6f0b5, #f0f6f060), url("${url}"), radial-gradient(ellipse 660px 320px at 51% 10%, #e3f1e8ae, transparent 92%), linear-gradient(160deg, #f9faf7 21%, #eff5ef 75%, #f8f8f0)`
    : undefined
})
// 顶栏的网络状态复刻首页：读同一份用户偏好算出当前生效网络；editable 固定 false 走纯展示态（span 而非按钮）。
const boardHeaderNetwork = computed<NetworkStatus | undefined>(() => {
  const viewer = base.value?.viewer
  if (!viewer) return undefined
  const choice = readNetworkPreference(viewer.username)
  return { choice, effective: effectiveNetwork(choice, window.location.hostname, base.value?.clientNetwork), editable: false }
})
// 响应时间角标只为展示显示效果：固定值，不发真实测速请求。
const boardHeaderLatency: Latency = 21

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
  siteConfigOpen.value = false
  preview.value = formPublic.value = false
  busy.value = verifying.value = identityRetry.value = revisionConflict.value = false
  failure.value = formProblem.value = libraryQuery.value = ''
  confirming.value = undefined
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
// 快照清空（换号、退出）时一并撤下顶栏的「查看访客页」，不等新的快照到达。
watch(() => base.value?.canPublish, (value) => { canPublish.value = value === true }, { immediate: true })
watch(error, cause => { if (cause instanceof ApiError && cause.status === 401) expireSession() })
watch(selectedPosition, resetCoordinates)
watch(libraryQuery, () => { libraryLimit.value = 16 })
watch([preview, () => base.value?.siteName], ([active, name]) => { document.title = `${active ? '首页草稿预览' : '布局配置'} · ${name ?? 'webStation'}` }, { immediate: true })

// 量取驱动缩放的两个宽度：窗口宽（钳到首页桌面档）与板面可用内容宽（画布内边距已归零，即滚动区内衬宽）。
function measureBoard() {
  shellWidth.value = document.documentElement.clientWidth
  boardWidth.value = Math.max(0, viewport.value?.clientWidth ?? 0)
}
function syncBoard() {
  measureBoard()
}
watch(viewport, (element) => {
  boardObserver?.disconnect()
  if (element && typeof ResizeObserver !== 'undefined') {
    boardObserver ??= new ResizeObserver(syncBoard)
    boardObserver.observe(element)
  }
  syncBoard()
}, { flush: 'post' })
watch([rows, () => draft.value?.items.length], () => { requestAnimationFrame(syncBoard) }, { flush: 'post' })
onMounted(() => { window.addEventListener('resize', syncBoard) })

const locked = computed(() => busy.value || verifying.value || identityRetry.value)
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

// 有未保存内容时，路由跳转和关闭页面都要先确认；浏览器的离开提示只能用原生对话框。
function shouldLeave() { return !guard.value || window.confirm('布局有未保存的修改，确定离开并丢弃本页草稿吗？') }
function unload(event: BeforeUnloadEvent) { if (guard.value) { event.preventDefault(); event.returnValue = '' } }
onBeforeRouteLeave(shouldLeave)
watch(guard, enabled => enabled ? window.addEventListener('beforeunload', unload) : window.removeEventListener('beforeunload', unload))
onUnmounted(() => { window.removeEventListener('resize', syncBoard); window.removeEventListener('beforeunload', unload); boardObserver?.disconnect(); clearPrivate() })

// 拖放、放置等操作的瞬时结果用轻提示：手机上操作位置离页顶很远，写在页顶的提示看不到。
function reportFailure(message: string) { if (message) notify(message) }
function reportStatus(message: string) { if (message) notify(message) }

function revealSelected(id: string) {
  // 小屏上画布独立滚动，放入卡片后把它滚到可见范围。
  requestAnimationFrame(() => grid.value?.element?.querySelector(`[data-card-id="${id}"]`)
    ?.scrollIntoView({ block: 'nearest', inline: 'nearest' }))
}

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

function select(cardId: string) {
  if (boardBlocked.value) return
  // 点选卡片时收起站点配置抽屉，两个侧拉框互斥。
  siteConfigOpen.value = false
  selectedId.value = cardId
}

// 站点配置抽屉：组件库上方入口点开，保存后把生效外观同步给画布复刻（顶栏与背景立即更新）。
function openSiteConfig() {
  siteConfigOpen.value = true
  selectedId.value = ''
}
function closeSiteConfig() {
  if (siteEditor.value?.dirty && !window.confirm('站点配置尚未保存，确定关闭吗？')) return
  siteConfigOpen.value = false
}
function onAppearanceSaved(effective: StationAppearance) {
  if (base.value) base.value = { ...base.value, appearance: effective }
}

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
  revealSelected(card.id)
  reportStatus('已放入草稿。可在卡片属性中调整位置和尺寸。')
}

function openNew(template: CardTemplate, proposed?: GridRect) {
  if (!draft.value || boardBlocked.value || !cardEditor(template.type)
      || !templates.value.some(entry => entry.type === template.type)) return
  if (draft.value.cards.length >= 1000) { notify('已达 1000 张卡片上限。'); return }
  const rect = slotFor(template, proposed)
  if (rect) {
    formPublic.value = false
    formProblem.value = ''
    form.value = { definition: template, rect, initial: { title: '', style: template.defaultStyle, config: {} } }
  }
}

function openEdit() {
  const card = selected.value
  const template = card && definition(card.type)
  if (boardBlocked.value || !card || !template || !cardEditor(template.type)) return
  if (card.configVersion !== template.configVersion) { notify('当前组件版本不能编辑这张卡片。'); return }
  formPublic.value = card.isPublic
  formProblem.value = ''
  form.value = { definition: template, cardId: card.id, initial: card }
}

function applyDetails(details: CardDraft) {
  const active = form.value, current = draft.value
  if (!active || !current || locked.value) return
  if (!active.cardId && !templates.value.some(template => template.type === active.definition.type)) {
    formProblem.value = '该组件已不在新增目录中，请取消新建表单。'
    return
  }
  if (active.cardId) {
    draft.value = { ...current, cards: current.cards.map(card => card.id === active.cardId
      ? { ...card, ...details, isPublic: base.value?.canPublish ? formPublic.value : card.isPublic } : card) }
  } else if (active.rect) {
    const rect = slotFor(active.definition, active.rect)
    if (!rect) { formProblem.value = '预留的位置已被占用或不再有效，请关闭表单后重新放置。'; return }
    const id = `tmp-${++tempId}`
    draft.value = { items: [...current.items, { ...rect, cardId: id }], cards: [...current.cards,
      { id, ...details, type: active.definition.type, configVersion: active.definition.configVersion, isPublic: base.value?.canPublish === true && formPublic.value }] }
    selectedId.value = id
    revealSelected(id)
  }
  form.value = undefined
  notify('资料已应用到草稿，尚未保存到首页。')
}

function setDraftPublication(value: boolean) {
  const current = draft.value, id = selectedId.value
  if (!current || !base.value?.canPublish || boardBlocked.value || !selectedPosition.value) return
  // 属性区只修改草稿。访客页不读此处状态，仍以一次完整布局保存为准。
  draft.value = { ...current, cards: current.cards.map(card => card.id === id ? { ...card, isPublic: value } : card) }
  notify('公开设置已应用到草稿，保存布局后生效。')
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
    notify('起始列、行、宽和高都必须填写整数。')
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
  notify(persisted ? '已从草稿移出，资料仍可重新放置。' : '已移除未保存的新卡片。')
}

// 把手既可拖动也可点按：键盘回车或鼠标点一下都放到第一个空位；拖动落下后浏览器仍会补发 click，这时不再重复添加。
function dragFrom(event: PointerEvent, template: CardTemplate, drop: (rect: GridRect) => void, size = template.defaultSize) {
  if (!boardBlocked.value) drag.start(event, { kind: 'add', rect: { x: 0, y: 0, ...size }, minimum: template.minSize, drop })
}

function tapHandle(add: () => void) {
  if (!drag.dragged.value && !boardBlocked.value) add()
}

function dragPlaced(event: PointerEvent, item: GridPosition, card: SavedCard, kind: 'move' | 'resize') {
  const template = definition(card.type)
  if (boardBlocked.value || !template) return
  select(item.cardId)
  drag.start(event, { kind, rect: item, currentId: item.cardId, minimum: template.minSize, drop: rect => moveCard(item.cardId, rect) })
}

function doReset() {
  confirming.value = undefined
  if (!base.value || locked.value) return
  form.value = undefined
  // 已知有更新时不解除修订冲突，仍需检查最新版本后才可继续保存。
  draft.value = draftFrom(base.value)
  selectedId.value = ''
  notify('已还原为本页加载时保存的布局。')
}

async function run(job: (signal: AbortSignal) => Promise<void>) {
  if (locked.value) return
  const controller = new AbortController()
  operation = controller
  busy.value = true
  failure.value = ''
  try {
    await job(controller.signal)
  } catch (error) {
    if (controller.signal.aborted) return
    const problem = error instanceof ApiError ? error : undefined
    if (problem?.status === 401) { expireSession(); return }
    if (problem?.code === 'PLUGIN_NOT_LISTED') {
      failure.value = '草稿包含已下架的新卡片。请移出这些新卡后再保存，已有卡片不受影响。'
      try {
        const listed = await loadCardTemplates(controller.signal)
        if (!controller.signal.aborted) useCatalog(listed)
      } catch {
        if (!controller.signal.aborted) useCatalog([])
      }
    } else if (problem?.code === 'PUBLISHING_FORBIDDEN') {
      revisionConflict.value = true
      latest.value = undefined
      failure.value = '此工作区的发布权限已变更，本次未保存。请检查最新版本。'
    } else if (problem?.code === 'REVISION_CONFLICT' || problem?.code === 'CARD_NOT_FOUND') {
      revisionConflict.value = true
      latest.value = undefined
      failure.value = '工作区已在别处更新，本次未覆盖任何资料。草稿仍在，请检查最新版本。'
    } else {
      const messages: Record<string, string> = {
        GRID_OVERLAP: '卡片位置有重叠。请调整后重试，草稿仍在。',
        GRID_BOUNDS: '卡片越出画布。请调整后重试，草稿仍在。',
        CARD_COUNT_LIMIT: '超过 1000 张卡片限额，草稿仍在。',
        CARD_DATA_LIMIT: '超过工作区 2 MiB 资料限额，草稿仍在。',
        INVALID_CARD_URL: '链接地址不符合要求，草稿仍在。',
      }
      failure.value = (problem?.code && messages[problem.code]) || '暂时无法确认操作结果。草稿仍在，可检查最新版本或重试。'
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
    notify('布局已保存到个人首页。')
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
    notify('已读取最新版本，尚未改动你的草稿。')
  })
}

function acceptLatest(merge: boolean) {
  if (!latest.value || boardBlocked.value) return
  if (merge) {
    const next = review.value?.merged
    if (!next) return
    adopt(latest.value, next)
    notify('已合并互不冲突的修改，请预览并重新保存。')
  } else confirming.value = 'discard'
}

function doDiscard() {
  confirming.value = undefined
  if (!latest.value) return
  adopt(latest.value, draftFrom(latest.value))
  notify('已载入最新保存的布局。')
}

function openPreview() {
  if (boardBlocked.value) return
  drag.cancel(); previewWidth.value = 'current'; preview.value = true; window.scrollTo(0, 0)
  void nextTick(() => previewClose.value?.focus({ preventScroll: true }))
}

function closePreview() {
  preview.value = false
  void nextTick(() => previewOpen.value?.focus({ preventScroll: true }))
}
</script>

<template>
  <!-- 身份复核期间隐藏编辑器但保留草稿；复核结果以页面内的状态呈现。 -->
  <p v-if="verifying" class="page-state" role="status">正在验证当前账号…</p>
  <div v-else-if="identityRetry" class="page-state">
    <p role="alert">暂时无法确认当前账号，草稿尚未丢弃。</p>
    <button class="button" type="button" @click="verifyIdentity">重新验证会话</button>
  </div>
  <div v-show="!verifying && !identityRetry" :aria-busy="pending || busy">
    <p v-if="pending" class="page-state" role="status">正在加载个人布局…</p>
    <div v-else-if="error && !(error instanceof ApiError && error.status === 401)" class="page-state">
      <p role="alert">暂时无法读取布局。</p>
      <button class="button" type="button" @click="refresh">重试</button>
    </div>
    <template v-else-if="base && draft">
      <PageHeading title="布局配置" lead="把要显示的卡片拖到画布，调整位置和大小，再保存到首页。">
        <template #actions>
          <span class="pill" :class="{ warn: dirty || pendingLocalInput }">{{ pendingLocalInput ? '表单待处理' : dirty ? '草稿未保存' : '已保存' }}</span>
          <button ref="previewOpen" class="button" type="button" :disabled="boardBlocked" @click="openPreview">预览首页</button>
          <button class="button subtle" type="button" :disabled="locked || !(dirty || pendingLocalInput)" @click="confirming = 'reset'">还原草稿</button>
          <button class="button primary" type="button" :disabled="!dirty || boardBlocked || revisionConflict" @click="save">保存到首页</button>
        </template>
      </PageHeading>
      <p v-if="failure" class="form-error page-error" role="alert">{{ failure }}</p>
      <p v-if="revisionConflict && !(review && latest)" class="page-state" role="alert">
        工作区已在别处更新，或发布权限已变更。草稿仍在，保存前需先核对最新版本。
        <button class="button" type="button" :disabled="boardBlocked" @click="checkLatest">检查最新版本</button>
      </p>
      <section v-if="review && latest" class="panel review-panel" aria-labelledby="review-heading">
        <div class="panel-head">
          <h2 id="review-heading">最新版本对照</h2>
          <p>本页基准：{{ base.revision }}；当前已保存：{{ latest.revision }}。</p>
        </div>
        <div class="panel-body">
          <p v-if="!review.differences.length">从本页基准起没有卡片资料或位置差异。</p>
          <ul v-else class="review-list"><li v-for="entry in review.differences" :key="entry.id">{{ entry.title }}：{{ entry.note }}</li></ul>
          <p v-for="message in review.conflicts" :key="message" class="form-error" role="alert">{{ message }}</p>
          <div class="row-actions">
            <button class="button tint" type="button" :disabled="boardBlocked || !review.merged" @click="acceptLatest(true)">合并无冲突的修改</button>
            <button class="button" type="button" :disabled="boardBlocked" @click="acceptLatest(false)">丢弃草稿并载入最新</button>
          </div>
        </div>
      </section>

      <div class="builder">
        <!-- 左列：站点配置入口紧贴组件库上方，堆叠在自己的容器里，不被右侧画布的行高撑开。 -->
        <div class="side-col">
          <button class="site-config-entry" type="button" :aria-expanded="siteConfigOpen" @click="siteConfigOpen ? closeSiteConfig() : openSiteConfig()">
            <StationIcon name="sliders" />
            <span>站点配置<small>站名、Logo、备案与背景</small></span>
          </button>
          <section class="panel library" aria-labelledby="library-title">
          <div class="panel-head">
            <h2 id="library-title">组件库</h2>
            <p>拖入画布或点「＋」放入草稿。</p>
          </div>
          <div class="library-items">
            <p class="lib-heading">平台组件</p>
            <div v-for="template in templates" :key="template.type" class="lib-row">
              <!-- 把手同时是拖动起点：按住组件图标拖入画布，或点「＋」放到第一个空位。 -->
              <button v-if="cardEditor(template.type)" type="button" class="editor-handle" :aria-label="`拖放${template.name}到画布`"
                @pointerdown="dragFrom($event, template, rect => openNew(template, rect))" @click="tapHandle(() => openNew(template))">
                <StationIcon :name="typeIcon(template.icon)" />
              </button>
              <span class="lib-text"><strong>{{ template.name }}</strong><small>{{ template.description }}</small></span>
              <button class="lib-add" type="button" :aria-label="`新建${template.name}卡`" :disabled="boardBlocked || !cardEditor(template.type)"
                @click="openNew(template)"><StationIcon name="add" /></button>
            </div>
            <p v-if="!templates.length" class="small-note">暂无可添加的组件。</p>
            <p class="lib-heading">我的未放置卡片</p>
            <label class="search">
              <StationIcon name="search" />
              <input v-model="libraryQuery" type="search" aria-label="按名称查找未放置卡片" placeholder="按名称查找" maxlength="128" autocomplete="off" />
            </label>
            <div v-for="card in available.slice(0, libraryLimit)" :key="card.id" class="lib-row">
              <button type="button" class="editor-handle" :aria-label="`拖放${card.title}到画布`"
                @pointerdown="definition(card.type) && dragFrom($event, definition(card.type)!, rect => place(card, rect), existingSize(card, definition(card.type)!))"
                @click="definition(card.type) && tapHandle(() => place(card))">
                <StationIcon :name="typeIcon(definition(card.type)?.icon)" />
              </button>
              <span class="lib-text"><strong>{{ card.title }}</strong><small>{{ definition(card.type)?.name ?? card.type }}</small></span>
              <button class="lib-add" type="button" :aria-label="`放置 ${card.title}`" :disabled="boardBlocked || !definition(card.type)"
                @click="place(card)"><StationIcon name="add" /></button>
            </div>
            <p v-if="!available.length" class="small-note">{{ libraryQuery ? '没有符合条件的卡片。' : '没有未放置的卡片。' }}</p>
            <button v-if="available.length > libraryLimit" class="text-button" type="button" @click="libraryLimit += 16">显示更多</button>
          </div>
          <div class="panel-tail">
            <RouterLink :to="{ name: 'cards' }">管理我的卡片 <StationIcon name="arrow" /></RouterLink>
          </div>
          </section>
        </div>

        <section class="panel board-panel" aria-label="网格画布">
          <!-- 操作说明只提供给读屏：画布底部的图例已经向看得见的用户说明拖柄和缩放角标。 -->
          <p id="board-help" class="sr-only">拖手柄移动、拖右下角改尺寸；也可点选卡片后在属性表单里精确调整。</p>
            <div ref="viewport" class="board-scroll" role="region" aria-label="可滚动的 24 列画布"
              aria-describedby="board-help" tabindex="0">
              <div class="board-pad" :style="boardVars">
                <!-- 画布近真实渲染：缩放间隔层撑出滚动高度，虚拟外壳按当前窗口的首页桌面宽度复刻，
                     内容在其中以首页比例排版后整体缩小；容器查询按未缩放的虚拟宽度计算，观感与首页一致。
                     顶栏是首页同一组件的纯展示复刻（inert＋指针穿透）；虚线格子只在拖动时出现，背景取与首页相同的当前背景图。 -->
                <div class="board-scale">
                  <div class="board-virtual" :style="boardBackground ? { backgroundImage: boardBackground } : undefined">
                    <div class="board-content">
                      <div class="board-header-replica" inert aria-hidden="true">
                        <StationHeader :name="base?.appearance?.name ?? base?.siteName ?? ''" :logo-url="base?.appearance?.logoUrl ?? null"
                          :visibility="base?.appearance?.visibility" :viewer="base?.viewer" :network="boardHeaderNetwork"
                          :latency="boardHeaderLatency" :can-publish="base?.canPublish" :pending="false" />
                      </div>
                      <div class="board-area">
                        <div class="cells" :class="{ 'large-grid': rows > 48, 'cells-on': boardDragging }" aria-hidden="true">
                          <span v-for="cell in rows > 48 ? 0 : COLUMNS * rows" :key="cell" />
                        </div>
                        <StationGrid ref="grid" :layout="currentGrid" :cards="draft.cards" :rows="rows" :candidate="ghost" :selected-id="selectedId"
                          :held-id="drag.held.value" label="编辑网格" canvas>
                          <template #controls="{ item, card }">
                            <div class="tile-controls">
                              <button class="pick-tile" type="button" :aria-label="`选择 ${card.title}`" :aria-pressed="selectedId === item.cardId"
                                :disabled="boardBlocked" @click="select(item.cardId)" />
                              <span class="editor-handle tile-grip" aria-hidden="true" @pointerdown="dragPlaced($event, item, card as SavedCard, 'move')">
                                <StationIcon name="move" />
                              </span>
                              <span class="resizer" aria-hidden="true" @pointerdown="dragPlaced($event, item, card as SavedCard, 'resize')">
                                <StationIcon name="resize" />
                              </span>
                            </div>
                          </template>
                        </StationGrid>
                      </div>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          <footer class="board-foot">
            <span><StationIcon name="move" />拖手柄移动</span>
            <span><StationIcon name="resize" />拖右下角改尺寸</span>
          </footer>
        </section>

        <!-- 卡片属性是半透明侧拉抽屉：点选画布卡片才滑出，平时完全让位给画布；inert 保证关闭态不可聚焦。 -->
        <section class="panel inspector" :class="{ open: !!selected }" :inert="!selected" aria-label="卡片属性">
          <div class="panel-head">
            <div>
              <h2 id="inspector-title" tabindex="-1">卡片属性</h2>
              <p>精确调整位置和大小。</p>
            </div>
            <button class="inspector-close" type="button" aria-label="关闭卡片属性" @click="selectedId = ''">×</button>
          </div>
          <div class="inspector-inner">
            <template v-if="selected && selectedPosition">
              <div class="inspector-title"><StationIcon :name="typeIcon(definition(selected.type)?.icon)" /><strong>{{ selected.title }}</strong></div>
              <p class="small-note">{{ definition(selected.type)?.name ?? selected.type }} · {{ selectedStyle }}</p>
              <button class="button subtle compact block" type="button" :disabled="boardBlocked || !cardEditor(selected.type)" @click="openEdit">卡片设置</button>
              <form id="geometry-form" class="geometry-form" novalidate @submit.prevent="applyCoordinates">
                <div class="inspector-grid">
                  <label v-for="field in coordinateFields" :key="field.key" class="field" :for="`pos-${field.key}`">{{ field.label }}
                    <input :id="`pos-${field.key}`" v-model.number="coordinates[field.key]" type="number" step="1" min="1"
                      :max="field.key === 'x' || field.key === 'w' ? COLUMNS : maxRows" :disabled="locked || !!form" />
                  </label>
                </div>
                <button class="button tint compact block" type="submit" :disabled="locked || !!form || !geometryDirty">应用位置尺寸</button>
                <button v-if="geometryDirty" class="text-button" type="button" :disabled="locked" @click="resetCoordinates">取消坐标修改</button>
              </form>
              <p class="small-note">位置从 1 起算。可用这些数值代替拖拽。</p>
              <template v-if="base.canPublish">
                <p class="small-note">已保存状态：{{ savedPublication }}</p>
                <CardPublication :model-value="selected.isPublic" :disabled="boardBlocked" :type="selected.type" draft @update:model-value="setDraftPublication" />
              </template>
              <button class="button danger compact block" type="button" :disabled="boardBlocked" @click="removeFromLayout">移出布局</button>
            </template>
          </div>
        </section>

        <!-- 站点配置抽屉：与卡片属性抽屉互斥（点卡片时收起），保存成功后画布顶栏与背景立即更新。 -->
        <section class="panel site-config" :class="{ open: siteConfigOpen }" :inert="!siteConfigOpen" aria-label="站点配置">
          <div class="panel-head">
            <div>
              <h2 id="site-config-title" tabindex="-1">站点配置</h2>
              <p>内容与「站点配置」页一致，保存后首页画布立即更新。</p>
            </div>
            <button class="inspector-close" type="button" aria-label="关闭站点配置" @click="closeSiteConfig">×</button>
          </div>
          <div class="site-config-body">
            <AppearanceEditor ref="siteEditor" @saved="onAppearanceSaved" />
          </div>
        </section>
      </div>
      <div class="layout-endnote">
        <StationIcon name="shield" /><span>首页只显示已放置并保存的卡片。移出布局不会删除卡片资料。</span>
        <button class="text-button" type="button" :disabled="boardBlocked" @click="checkLatest">检查最新版本</button>
      </div>
    </template>
  </div>

  <!-- 首页草稿预览：覆盖整页的浮层，复用与首页完全相同的导航组件，宽度切换只作用于其中的画布。 -->
  <Teleport to="body">
    <div v-if="preview && base && draft && !verifying && !identityRetry" class="preview-shell" @keydown.esc.stop="closePreview">
      <div class="preview-frame" :data-width="previewWidth">
        <StationView :site-name="base.siteName" :viewer="base.viewer" :appearance="base.appearance" :pending="false" :layout="currentGrid"
          :cards="draft.cards" :client-network="base.clientNetwork" :can-publish="base.canPublish" />
      </div>
      <nav class="panel preview-tools" aria-label="首页草稿预览控制">
        <strong>个人草稿预览</strong>
        <label class="field" for="preview-width">预览宽度
          <select id="preview-width" v-model="previewWidth">
            <option value="current">当前窗口</option><option value="tablet">平板</option><option value="phone">手机</option>
          </select>
        </label>
        <button ref="previewClose" class="button" type="button" @click="closePreview">返回编辑</button>
      </nav>
    </div>
  </Teleport>

  <AppDialog v-if="form && editor" :title="form.cardId ? '编辑卡片资料' : `新建${form.definition.name}卡`"
    description="资料和位置一起保存。现在只将改动应用到草稿。" :locked="locked" @close="form = undefined">
    <component :is="editor" :definition="form.definition" :initial="form.initial" :preview="cardView(form.definition.type)"
      form-id="layout-card-form" :disabled="locked" :stale="false" @save="applyDetails">
      <template v-if="base?.canPublish" #platform-options>
        <CardPublication v-model="formPublic" :disabled="locked" :type="form.definition.type" draft />
      </template>
    </component>
    <p v-if="formProblem" class="form-error" role="alert">{{ formProblem }}</p>
    <template #actions>
      <button class="button" type="button" :disabled="locked" @click="form = undefined">取消</button>
      <button class="button primary" type="submit" form="layout-card-form" :disabled="locked">应用到草稿</button>
    </template>
  </AppDialog>

  <ConfirmDialog v-if="confirming" :title="confirming === 'reset' ? '还原布局草稿？' : '丢弃当前草稿？'"
    :message="confirming === 'reset' ? '丢弃未保存的布局调整。已保存的首页和卡片资料不会变化。' : '丢弃当前草稿里的修改，改为载入最新保存的布局。'"
    :confirm-label="confirming === 'reset' ? '确认还原' : '丢弃并载入最新'" danger :busy="busy"
    @confirm="confirming === 'reset' ? doReset() : doDiscard()" @cancel="confirming = undefined" />
</template>
