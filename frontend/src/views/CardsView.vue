<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import {
  ApiError, createCard, deleteCard, loadCard, loadCards, loadCardTemplates, saveCard,
  type CardDraft, type CardSummary, type CardTemplate,
} from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import CardPublication from '../cards/CardPublication.vue'
import { publicationLabel } from '../cards/publication'
import { CARD_TITLE_LIMIT, codePointLength } from '../cards/linkDraft'
import { cardEditor, cardView } from '../cards/registry'
import { knownTemplates } from '../cards/catalog'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const nameInput = ref('')
const typeInput = ref('')
let criteria = { query: '', type: '', page: 1 }
let knownUsername: string | undefined
const notice = ref('')
const formError = ref('')
const needsRefresh = ref(false)
const busy = ref(false)
const publishChoice = ref(false)
let operation: AbortController | undefined
const editor = shallowRef<{ id?: string; definition: CardTemplate; revision: number; initial: CardDraft }>()
const confirmation = shallowRef<{ card: CardSummary; revision: number }>()
const deletePrompt = ref<HTMLDivElement>()

function resetFilters() {
  nameInput.value = ''
  typeInput.value = ''
  criteria = { query: '', type: '', page: 1 }
}

function clearIdentityState() {
  resetFilters()
  notice.value = ''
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
}, { onInvalidate: clearIdentityState })

function clearAction() {
  operation?.abort()
  operation = undefined
  busy.value = false
  editor.value = undefined
  publishChoice.value = false
  confirmation.value = undefined
  formError.value = ''
  needsRefresh.value = false
}

watch(state, current => { if (!current) clearAction() }, { flush: 'sync' })
onUnmounted(clearAction)
watchEffect(() => { document.title = `数据管理 · ${state.value?.list.viewer?.siteName ?? 'webStation'}` })

function lostSession(failure: unknown) {
  if (!(failure instanceof ApiError) || failure.status !== 401) return false
  clear()
  clearIdentityState()
  void router.replace('/login')
  return true
}
watch(error, lostSession)

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  clearIdentityState()
  announceSessionChange(false)
  await router.replace('/')
})
const blocked = computed(() => busy.value || signingOut.value)
const listBlocked = computed(() => blocked.value || !!editor.value || !!confirmation.value || needsRefresh.value)
const activeEditor = computed(() => editor.value && cardEditor(editor.value.definition.type))
const preview = computed(() => editor.value && cardView(editor.value.definition.type))

const definitions = computed(() => knownTemplates(state.value?.templates ?? [], state.value?.list.installed ?? []))
function templateFor(type: string) {
  return definitions.value.find(template => template.type === type)
}
function styleLabel(card: CardSummary) {
  return templateFor(card.type)?.styles.find(style => style.id === card.style)?.label ?? card.style
}

function search() {
  if (listBlocked.value) return
  const query = nameInput.value.trim()
  if (codePointLength(query) > CARD_TITLE_LIMIT) {
    formError.value = `请输入不超过 ${CARD_TITLE_LIMIT} 个字符的搜索词。`
    return
  }
  notice.value = ''
  criteria = { query, type: typeInput.value, page: 1 }
  void refresh()
}

function turnPage(direction: number) {
  if (listBlocked.value || !state.value) return
  notice.value = ''
  criteria.page = state.value.list.page + direction
  void refresh()
}

function openCreate(definition: CardTemplate) {
  if (listBlocked.value || !state.value) return
  clearAction()
  notice.value = ''
  editor.value = { definition, revision: state.value.list.revision, initial: { title: '', style: definition.defaultStyle, config: {} } }
}

async function perform(run: (signal: AbortSignal) => Promise<void>) {
  if (blocked.value || needsRefresh.value) return
  formError.value = ''
  notice.value = ''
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
  const username = state.value?.list.viewer.username
  if (!active || !username) return
  // 省略未改动的公开标志，普通账号始终只提交可编辑的资料字段。
  const payload = state.value?.list.canPublish && publishChoice.value !== (active.initial.isPublic ?? false)
    ? { ...draft, isPublic: publishChoice.value } : draft
  void perform(async (signal) => {
    if (active.id) await saveCard(username, active.id, active.revision, payload, signal)
    else await createCard(username, active.definition.type, active.revision, payload, signal)
    if (signal.aborted) return
    notice.value = active.id ? '卡片已保存。' : '卡片已新建，尚未放置。'
    // 清除筛选，让新建卡片出现在列表第一页。
    if (!active.id) resetFilters()
    void refresh()
  })
}

function withdraw(card: CardSummary) {
  const list = state.value?.list
  if (listBlocked.value || !list?.canPublish || !card.isPublic) return
  void perform(async signal => {
    await saveCard(list.viewer.username, card.id, list.revision, { isPublic: false }, signal)
    if (signal.aborted) return
    notice.value = '已撤回公开，卡片仍保留在个人工作区。'
    void refresh()
  })
}

function askDelete(card: CardSummary) {
  if (listBlocked.value || !state.value) return
  clearAction()
  notice.value = ''
  confirmation.value = { card, revision: state.value.list.revision }
  void nextTick(() => deletePrompt.value?.focus())
}

function confirmDelete() {
  const active = confirmation.value
  const username = state.value?.list.viewer.username
  if (!active || !username) return
  void perform(async (signal) => {
    await deleteCard(username, active.card.id, active.revision, signal)
    if (signal.aborted) return
    notice.value = '卡片已删除。'
    void refresh()
  })
}
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="state?.list.viewer" :signing-out="blocked" :can-publish="state?.list.canPublish" navigation @logout="signOut" />
    <main id="main-content" class="document-page cards-page" tabindex="-1" :aria-busy="pending || busy">
      <h1>数据管理</h1>
      <p v-if="pending" role="status">正在加载个人卡片…</p>
      <template v-else-if="error && !(error instanceof ApiError && error.status === 401)">
        <p role="alert">暂时无法加载卡片数据，请稍后重试。</p>
        <button class="outline-link" type="button" @click="refresh">重试</button>
      </template>
      <template v-else-if="state">
        <p>「已展示」表示已保存到个人首页。位置和尺寸请到布局配置调整。</p>
        <p class="card-actions"><RouterLink to="/workspace/layout">打开布局配置</RouterLink>
          <RouterLink to="/workspace/backup">导入与导出</RouterLink>
          <RouterLink v-if="state.list.canPublish" to="/?view=public" target="_blank" rel="noopener">查看访客页</RouterLink></p>
        <p v-if="notice" role="status">{{ notice }}</p>
        <p v-if="signOutFailed" role="alert">暂时无法确认退出，请重试。</p>
        <section aria-labelledby="template-heading">
          <h2 id="template-heading">内置模板</h2>
          <p v-if="!state.templates.length">暂无可添加的组件，已有卡片仍可维护。</p>
          <ul class="card-templates">
            <li v-for="template in state.templates" :key="template.type">
              <strong>{{ template.name }}</strong> · {{ template.description }}
              <button v-if="cardEditor(template.type)" class="outline-link" type="button" :disabled="listBlocked"
                @click="openCreate(template)">新建{{ template.name }}卡</button>
              <small v-else>编辑组件不可用。</small>
            </li>
          </ul>
        </section>
        <section v-if="editor && activeEditor" aria-labelledby="card-form-heading">
          <h2 id="card-form-heading">{{ editor.id ? '编辑' : '新建' }}{{ editor.definition.name }}卡</h2>
          <component :is="activeEditor" :definition="editor.definition" :initial="editor.initial" :preview="preview"
            :disabled="blocked" :stale="needsRefresh" @save="submitCard">
            <template v-if="state.list.canPublish" #platform-options>
              <CardPublication v-model="publishChoice" :disabled="blocked || needsRefresh" />
            </template>
          </component>
          <button v-if="!needsRefresh" class="outline-link cancel-card" type="button" :disabled="blocked" @click="clearAction">取消编辑</button>
        </section>
        <div v-if="confirmation" ref="deletePrompt" class="status-panel" role="group" tabindex="-1" aria-label="删除卡片确认">
          <p>确认删除「{{ confirmation.card.title }}」？删除会一并移除首页位置且无法撤销。</p>
          <div v-if="!needsRefresh" class="card-actions">
            <button type="button" :disabled="blocked" @click="clearAction">取消删除</button>
            <button type="button" :disabled="blocked" @click="confirmDelete">确认删除</button>
          </div>
        </div>
        <p v-if="formError" class="form-error" role="alert">{{ formError }}</p>
        <button v-if="needsRefresh" class="outline-link" type="button" :disabled="blocked" @click="refresh">取消操作并刷新列表</button>
        <section aria-labelledby="card-list-heading">
          <h2 id="card-list-heading">我的卡片</h2>
          <form class="card-actions filters" method="get" @submit.prevent="search">
            <label for="card-query">名称</label>
            <input id="card-query" v-model="nameInput" :maxlength="CARD_TITLE_LIMIT * 2" autocomplete="off" :disabled="listBlocked" />
            <label for="card-type">类型</label>
            <select id="card-type" v-model="typeInput" :disabled="listBlocked">
              <option value="">全部</option>
              <option v-for="template in definitions" :key="template.type" :value="template.type">{{ template.name }}</option>
            </select>
            <button class="outline-link" type="submit" :disabled="listBlocked">搜索</button>
          </form>
          <p v-if="!state.list.items.length">没有符合条件的卡片。</p>
          <ul v-else class="card-list">
            <li v-for="card in state.list.items" :key="card.id">
              <div class="card-summary">
                <strong>{{ card.title }}</strong>
                <small>{{ templateFor(card.type)?.name ?? card.type }} · {{ styleLabel(card) }} · {{ card.placed ? '已展示' : '未放置' }}</small>
                <small v-if="state.list.canPublish">{{ publicationLabel(card.isPublic, card.placed) }}</small>
              </div>
              <div class="card-actions">
                <button v-if="cardEditor(card.type) && templateFor(card.type)" class="outline-link" type="button" :disabled="listBlocked"
                  :aria-label="`编辑 ${card.title}`" @click="openEdit(card)">编辑</button>
                <button v-if="state.list.canPublish && card.isPublic" class="outline-link" type="button" :disabled="listBlocked"
                  :aria-label="`撤回公开 ${card.title}`" @click="withdraw(card)">撤回公开</button>
                <button class="outline-link" type="button" :disabled="listBlocked"
                  :aria-label="`删除 ${card.title}`" @click="askDelete(card)">删除</button>
              </div>
            </li>
          </ul>
          <nav class="card-actions card-pages" aria-label="卡片分页">
            <button class="outline-link" type="button" :disabled="listBlocked || state.list.page === 1" @click="turnPage(-1)">上一页</button>
            <span>第 {{ state.list.page }} 页</span>
            <button class="outline-link" type="button" :disabled="listBlocked || !state.list.hasMore" @click="turnPage(1)">下一页</button>
          </nav>
        </section>
      </template>
      <p><RouterLink to="/workspace">返回个人后台</RouterLink></p>
    </main>
  </div>
</template>

<style scoped>
.cards-page { max-width: 84ch; }
.cards-page section { border-top: 1px solid var(--border); padding-top: 8px; margin-block: 16px; }
.card-templates, .card-list { list-style: none; margin: 0; padding: 0; }
.card-templates li, .card-list li, .card-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.card-list li { justify-content: space-between; border-bottom: 1px solid var(--border); padding: 10px 0; }
.card-summary { display: grid; gap: 3px; min-width: 0; overflow-wrap: anywhere; }
.card-pages, .cancel-card { margin-top: 10px; }
.filters input, .filters select { min-height: 40px; max-width: 100%; padding: 6px 8px; border: 1px solid var(--border); border-radius: 8px; font: inherit; }
.filters input { width: min(24ch, 100%); }
</style>
