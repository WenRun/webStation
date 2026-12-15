<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import {
  ApiError, createCard, deleteCard, loadCard, loadCards, loadCardTemplates, loadSession, saveCard,
  type CardDraft, type CardPage, type CardSummary, type CardTemplate,
} from '../app/api'
import { announceSessionChange, useSessionRead } from '../app/session'
import AppDialog from '../app/dialog/AppDialog.vue'
import ConfirmDialog from '../app/dialog/ConfirmDialog.vue'
import StationIcon from '../app/StationIcon.vue'
import { typeIcon } from '../app/icons'
import { notify } from '../app/toast'
import CardPublication from '../cards/CardPublication.vue'
import { publicationLabel } from '../cards/publication'
import { CARD_TITLE_LIMIT, codePointLength } from '../cards/linkDraft'
import { cardEditor, cardView } from '../cards/registry'
import { knownTemplates } from '../cards/catalog'
import PageHeading from '../workspace/PageHeading.vue'
import { injectWorkspace } from '../workspace/context'

// 输入停顿后再发起搜索，避免每个字符都请求一次列表。
const SEARCH_DELAY = 250
type Loaded = { list: CardPage; templates: CardTemplate[] }
const router = useRouter()
// 发布权限回填给后台外壳，顶栏据此显示「查看访客页」。
const { canPublish } = injectWorkspace()
const nameInput = ref('')
const typeInput = ref('')
let criteria = { query: '', type: '', page: 1 }
let knownUsername: string | undefined
const formError = ref('')
const needsRefresh = ref(false)
const busy = ref(false)
const publishChoice = ref(false)
let operation: AbortController | undefined
const editor = shallowRef<{ id?: string; definition: CardTemplate; revision: number; initial: CardDraft }>()
const confirmation = shallowRef<{ card: CardSummary; revision: number }>()
const picking = ref(false)
let typing: ReturnType<typeof setTimeout> | undefined
let silent = false
// 搜索、翻页引起的重新读取期间保留上一份列表，避免每次输入都整页闪成加载状态；会话失效时不保留。
const previous = shallowRef<Loaded>()
const keeping = ref(false)

function resetFilters() {
  silent = true
  nameInput.value = ''
  typeInput.value = ''
  silent = false
  clearTimeout(typing)
  criteria = { query: '', type: '', page: 1 }
}

function clearIdentityState() {
  previous.value = undefined
  resetFilters()
}

const { value: state, error, pending, refresh, clear } = useSessionRead(async (signal) => {
  const [templates, first] = await Promise.all([
    loadCardTemplates(signal), loadCards(criteria.query, criteria.type, criteria.page, signal),
  ])
  let list = first
  if (signal.aborted) return { list, templates }
  // 响应附带实际读取身份；即使漏收其他页的通知，也不能沿用旧账号的筛选和操作状态。
  if (knownUsername && knownUsername !== list.viewer.username) {
    clearIdentityState()
    list = await loadCards('', '', 1, signal)
  } else if (list.page > 1 && list.items.length === 0) {
    criteria.page = 1
    list = await loadCards(criteria.query, criteria.type, 1, signal)
  }
  if (!signal.aborted) knownUsername = list.viewer.username
  return { list, templates }
}, { onInvalidate: clearIdentityState, onForeground: () => { void confirmIdentity() } })

// 回到前台先核对身份：同一账号时保留筛选条件和正在编辑的卡片表单，换号或会话失效才清空重来。
let identityProbe: AbortController | undefined
async function confirmIdentity() {
  const current = state.value
  if (!current) { if (!pending.value) void refresh(); return }
  identityProbe?.abort()
  const request = new AbortController()
  identityProbe = request
  try {
    const viewer = await loadSession(request.signal)
    if (request.signal.aborted) return
    if (viewer.username !== current.list.viewer.username) { clearIdentityState(); void refresh() }
  } catch (failure) {
    if (request.signal.aborted) return
    // 网络等原因读不到会话时保持页面现状；之后的保存、删除仍会逐项校验会话和修订号。
    if (failure instanceof ApiError && failure.status === 401) lostSession(failure)
  }
}

function clearAction() {
  operation?.abort()
  operation = undefined
  busy.value = false
  editor.value = undefined
  picking.value = false
  publishChoice.value = false
  confirmation.value = undefined
  formError.value = ''
  needsRefresh.value = false
}

watch(state, (current) => {
  if (current) previous.value = current
  else clearAction()
}, { flush: 'sync' })
onUnmounted(() => { clearAction(); clearTimeout(typing); identityProbe?.abort(); previous.value = undefined })
watchEffect(() => { document.title = `数据管理 · ${state.value?.list.viewer?.siteName ?? 'webStation'}` })

function lostSession(failure: unknown) {
  if (!(failure instanceof ApiError) || failure.status !== 401) return false
  clear()
  clearIdentityState()
  void router.replace('/login')
  return true
}
watch(error, lostSession)

const blocked = computed(() => busy.value)
const listBlocked = computed(() => blocked.value || !!editor.value || !!confirmation.value || picking.value || needsRefresh.value)
const shown = computed(() => state.value ?? (keeping.value ? previous.value : undefined))
const activeEditor = computed(() => editor.value && cardEditor(editor.value.definition.type))
const preview = computed(() => editor.value && cardView(editor.value.definition.type))

const definitions = computed(() => knownTemplates(state.value?.templates ?? previous.value?.templates ?? [],
  state.value?.list.installed ?? previous.value?.list.installed ?? []))
const creatable = computed(() => definitions.value.filter(template => cardEditor(template.type)))
const counts = computed(() => {
  const loaded = shown.value?.list.counts
  return { total: loaded?.total ?? 0, placed: loaded?.placed ?? 0 }
})
// 快照清空（换号、退出）时一并撤下顶栏的「查看访客页」，不等新的快照到达。
watch(() => state.value?.list.canPublish, (value) => { canPublish.value = value === true }, { immediate: true })

function templateFor(type: string) {
  return definitions.value.find(template => template.type === type)
}
function styleLabel(card: CardSummary) {
  return templateFor(card.type)?.styles.find(style => style.id === card.style)?.label ?? card.style
}

async function reload() {
  // 只在用户主动搜索、翻页或改类型时保留上一份列表；会话重查等外部触发的清空不保留旧账号内容。
  keeping.value = true
  try { await refresh() } finally { keeping.value = false }
}

function submitSearch(value: string) {
  if (listBlocked.value) return
  const query = value.trim()
  if (codePointLength(query) > CARD_TITLE_LIMIT) {
    formError.value = `请输入不超过 ${CARD_TITLE_LIMIT} 个字符的搜索词。`
    return
  }
  formError.value = ''
  if (query === criteria.query && criteria.page === 1) return
  criteria = { query, type: typeInput.value, page: 1 }
  void reload()
}

watch(nameInput, (value) => {
  if (silent) return
  clearTimeout(typing)
  typing = setTimeout(() => submitSearch(value), SEARCH_DELAY)
})

function chooseType(type: string) {
  if (listBlocked.value || type === typeInput.value) return
  typeInput.value = type
  formError.value = ''
  criteria = { query: nameInput.value.trim(), type, page: 1 }
  void reload()
}

function turnPage(direction: number) {
  if (listBlocked.value || !state.value) return
  criteria.page = state.value.list.page + direction
  void reload()
}

function openCreate() {
  if (listBlocked.value || !state.value) return
  const [first, ...more] = creatable.value
  if (!first) return
  if (more.length) picking.value = true
  else startCreate(first)
}

function startCreate(definition: CardTemplate) {
  if (blocked.value || !state.value) return
  formError.value = ''
  picking.value = false
  editor.value = { definition, revision: state.value.list.revision, initial: { title: '', style: definition.defaultStyle, config: {} } }
}

async function perform(run: (signal: AbortSignal) => Promise<void>) {
  if (blocked.value || needsRefresh.value) return
  formError.value = ''
  busy.value = true
  const request = new AbortController()
  operation = request
  try {
    await run(request.signal)
  } catch (failure) {
    if (request.signal.aborted || lostSession(failure)) return
    const detail = failure instanceof ApiError ? failure : undefined
    const messages: Record<string, string> = {
      REVISION_CONFLICT: '资料已在别处更新，本次操作没有保存。请取消当前操作并刷新列表，再按最新资料重试。',
      CARD_NOT_FOUND: '卡片已删除或不可访问，请刷新列表。',
      PLUGIN_NOT_LISTED: '此组件已下架，不能新建；请取消操作并刷新目录。',
      CARD_COUNT_LIMIT: '已达 1000 张卡片上限，请删除不需要的卡片后再新建。',
      CARD_DATA_LIMIT: '工作区卡片资料已达 2 MiB 限额，请缩减资料后重试。',
      INVALID_CARD_TITLE: '请输入有效的卡片名称，不超过 64 个字符。',
      INVALID_CARD_URL: '请检查内外网地址，至少填写一个有效的 HTTP(S) 地址且不含用户名或密码。',
      INVALID_CARD_STYLE: '当前样式不可用，请重新选择。',
      UNSUPPORTED_CARD_CONFIG_VERSION: '当前版本不能编辑这张卡片。',
      PUBLISHING_FORBIDDEN: '此工作区的发布权限已变更，请刷新列表。',
    }
    if (detail?.status === 403 && detail.code !== 'PUBLISHING_FORBIDDEN') {
      // 令牌和会话不匹配时禁用旧表单，重新读取当前账号，而不是自动重发私有输入。
      clearIdentityState()
      void refresh()
      return
    }
    needsRefresh.value = ['REVISION_CONFLICT', 'CARD_NOT_FOUND', 'PUBLISHING_FORBIDDEN', 'PLUGIN_NOT_LISTED'].includes(detail?.code ?? '')
    formError.value = (detail?.code && messages[detail.code]) || '暂时无法完成操作，请重试。'
  } finally {
    if (operation === request) {
      busy.value = false
      operation = undefined
    }
  }
}

function openEdit(card: CardSummary) {
  if (listBlocked.value) return
  const definition = templateFor(card.type)
  if (!definition) return
  void perform(async (signal) => {
    const snapshot = await loadCard(card.id, signal)
    if (signal.aborted) return
    if (snapshot.card.configVersion !== definition.configVersion) {
      formError.value = '当前版本不能编辑这张卡片。'
      return
    }
    // 编辑以详情快照为基准，不用可能早于单卡数据的列表修订号。
    publishChoice.value = snapshot.card.isPublic
    editor.value = { id: card.id, definition, revision: snapshot.revision, initial: snapshot.card }
  })
}

function submitCard(draft: CardDraft) {
  const active = editor.value
  const list = shown.value?.list
  if (!active || !list) return
  // 省略未改动的公开标志，普通账号始终只提交可编辑的资料字段。
  const payload = list.canPublish && publishChoice.value !== (active.initial.isPublic ?? false)
    ? { ...draft, isPublic: publishChoice.value } : draft
  void perform(async (signal) => {
    if (active.id) await saveCard(list.viewer.username, active.id, active.revision, payload, signal)
    else await createCard(list.viewer.username, active.definition.type, active.revision, payload, signal)
    if (signal.aborted) return
    notify(active.id ? '卡片已保存。' : '卡片已新建，尚未放置。')
    // 清除筛选，让新建卡片出现在列表第一页。
    if (!active.id) resetFilters()
    void reload()
  })
}

function withdraw(card: CardSummary) {
  const list = shown.value?.list
  if (listBlocked.value || !list?.canPublish || !card.isPublic) return
  void perform(async signal => {
    await saveCard(list.viewer.username, card.id, list.revision, { isPublic: false }, signal)
    if (signal.aborted) return
    notify('已撤回公开，卡片仍保留在个人工作区。')
    void reload()
  })
}

function askDelete(card: CardSummary) {
  if (listBlocked.value || !state.value) return
  clearAction()
  confirmation.value = { card, revision: state.value.list.revision }
}

function confirmDelete() {
  const active = confirmation.value
  const username = shown.value?.list.viewer.username
  if (!active || !username) return
  void perform(async (signal) => {
    await deleteCard(username, active.card.id, active.revision, signal)
    if (signal.aborted) return
    notify('卡片已删除。')
    void reload()
  })
}
</script>

<template>
  <PageHeading title="数据管理" lead="管理自己的卡片、内容和样式。布局位置和大小在「布局配置」调整。">
    <template #actions>
      <RouterLink class="button subtle" :to="{ name: 'backup' }">导入与导出</RouterLink>
      <button class="button primary" type="button" :disabled="listBlocked || !creatable.length" @click="openCreate">
        <StationIcon name="add" />新建卡片
      </button>
    </template>
  </PageHeading>
  <p v-if="pending && !shown" class="page-state" role="status">正在加载个人卡片…</p>
  <div v-else-if="error && !shown && !(error instanceof ApiError && error.status === 401)" class="page-state">
    <p role="alert">暂时无法加载卡片数据，请稍后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
  <template v-else-if="shown">
    <p v-if="formError" class="form-error page-error" role="alert">{{ formError }}</p>
    <p v-if="needsRefresh" class="page-state" role="alert">
      当前操作没有完成，列表可能已在别处更新。
      <button class="button" type="button" :disabled="blocked" @click="refresh">取消操作并刷新列表</button>
    </p>
    <div class="data-stats" aria-label="卡片统计">
      <div class="metric">我的卡片<strong>{{ counts.total }}</strong></div>
      <div class="metric">首页已展示<strong>{{ counts.placed }}</strong></div>
      <div class="metric">尚未放置<strong>{{ counts.total - counts.placed }}</strong></div>
    </div>
    <section class="panel data-panel" aria-label="组件数据">
      <div class="data-tabs" role="group" aria-label="卡片类型">
        <button type="button" :aria-pressed="typeInput === ''" :disabled="listBlocked" @click="chooseType('')">全部卡片</button>
        <button v-for="template in definitions" :key="template.type" type="button" :aria-pressed="typeInput === template.type"
          :disabled="listBlocked" @click="chooseType(template.type)">{{ template.name }}</button>
      </div>
      <div class="data-toolbar">
        <label class="search">
          <StationIcon name="search" />
          <input v-model="nameInput" type="search" aria-label="查找卡片名称" placeholder="查找卡片名称" :maxlength="CARD_TITLE_LIMIT * 2"
            autocomplete="off" :disabled="listBlocked" aria-describedby="search-hint" />
        </label>
      </div>
      <p id="search-hint" class="sr-only">输入名称后自动搜索。「已放置」表示卡片已保存到个人首页。</p>
      <div class="data-table">
        <table>
          <thead>
            <tr><th scope="col">卡片</th><th scope="col">内容</th><th scope="col">首页状态</th><th scope="col">操作</th></tr>
          </thead>
          <tbody>
            <tr v-for="card in shown.list.items" :key="card.id">
              <td>
                <div class="inline">
                  <span class="icon-small" aria-hidden="true"><StationIcon :name="typeIcon(templateFor(card.type)?.icon)" /></span>
                  <div>
                    <strong>{{ card.title }}</strong>
                    <small>{{ templateFor(card.type)?.name ?? card.type }} · {{ styleLabel(card) }}</small>
                  </div>
                </div>
              </td>
              <td>
                <p v-if="card.lanUrl" class="address"><span>内网</span>{{ card.lanUrl }}</p>
                <p v-if="card.wanUrl" class="address"><span>外网</span>{{ card.wanUrl }}</p>
                <small v-if="!card.lanUrl && !card.wanUrl">—</small>
              </td>
              <td>
                <div class="card-status">
                  <span class="pill" :class="{ neutral: !card.placed }">{{ card.placed ? '已放置' : '未放置' }}</span>
                  <small v-if="shown.list.canPublish">{{ publicationLabel(card.isPublic, card.placed) }}</small>
                </div>
              </td>
              <td>
                <div class="cell-actions">
                  <button v-if="cardEditor(card.type) && templateFor(card.type)" class="button" type="button" :disabled="listBlocked"
                    :aria-label="`编辑 ${card.title}`" @click="openEdit(card)">编辑</button>
                  <button v-if="shown.list.canPublish && card.isPublic" class="button" type="button" :disabled="listBlocked"
                    :aria-label="`撤回公开 ${card.title}`" @click="withdraw(card)">撤回公开</button>
                  <button class="button danger" type="button" :disabled="listBlocked"
                    :aria-label="`删除 ${card.title}`" @click="askDelete(card)">删除</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <footer class="data-foot">
        <span>{{ shown.list.items.length ? `本页 ${shown.list.items.length} 张` : '没有符合条件的卡片。' }}</span>
        <nav class="pager" aria-label="卡片分页">
          <button class="button" type="button" :disabled="listBlocked || shown.list.page === 1" @click="turnPage(-1)">上一页</button>
          <span>第 {{ shown.list.page }} 页</span>
          <button class="button" type="button" :disabled="listBlocked || !shown.list.hasMore" @click="turnPage(1)">下一页</button>
        </nav>
      </footer>
    </section>

    <AppDialog v-if="picking" title="选择组件" description="选择要新建的卡片类型。" @close="clearAction">
      <button v-for="template in creatable" :key="template.type" class="button template-option" type="button" @click="startCreate(template)">
        <span><strong>{{ template.name }}</strong><small>{{ template.description }}</small></span>
      </button>
    </AppDialog>

    <AppDialog v-if="editor && activeEditor" :title="`${editor.id ? '编辑' : '新建'}${editor.definition.name}卡`" :locked="blocked" @close="clearAction">
      <component :is="activeEditor" :definition="editor.definition" :initial="editor.initial" :preview="preview" form-id="card-form"
        :disabled="blocked" :stale="needsRefresh" @save="submitCard">
        <template v-if="shown.list.canPublish" #platform-options>
          <CardPublication v-model="publishChoice" :disabled="blocked || needsRefresh" :type="editor.definition.type" />
        </template>
      </component>
      <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
      <template #actions>
        <button v-if="needsRefresh" class="button" type="button" :disabled="blocked" @click="refresh">取消操作并刷新列表</button>
        <button v-else class="button" type="button" :disabled="blocked" @click="clearAction">取消</button>
        <button class="button primary" type="submit" form="card-form" :disabled="blocked || needsRefresh">
          {{ editor.id ? '保存修改' : '保存卡片' }}
        </button>
      </template>
    </AppDialog>

    <ConfirmDialog v-if="confirmation" title="删除卡片" :message="`确认删除「${confirmation.card.title}」？删除会一并移除首页位置且无法撤销。`"
      confirm-label="确认删除" danger :busy="busy" @confirm="confirmDelete" @cancel="clearAction" />
  </template>
</template>
