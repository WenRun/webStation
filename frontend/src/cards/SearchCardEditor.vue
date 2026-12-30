<script setup lang="ts">
import { nextTick, reactive, ref, type Component } from 'vue'
import type { CardDraft, CardTemplate } from '../app/api'
import { CARD_TITLE_LIMIT } from './linkDraft'
import { MAX_ENGINES, readSearchConfig, type SearchEngine } from './searchNavigate'
import { buildEngine, buildSearchDraft } from './searchDraft'
import { readEngineIcon } from './searchIcon'
import SearchEngineIcon from './SearchEngineIcon.vue'
import { useAutomaticCardDraft } from './useAutomaticCardDraft'

const props = defineProps<{ guest?: boolean; auto?: boolean; definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; formId: string }>()
const emit = defineEmits<{ save: [draft: CardDraft]; validity: [valid: boolean] }>()

const fields = reactive({ title: props.initial.title, style: props.initial.style, ...readSearchConfig(props.initial.config) })
const editing = ref<{ index: number; item: SearchEngine }>()
const nameInput = ref<HTMLInputElement>()
const fileInput = ref<HTMLInputElement>()
const reading = ref(false)
const validation = ref('')

function edit(index: number) {
  if (props.auto && editing.value) finishEditing()
  // 切换时丢弃尚未完成的行编辑，避免把未校验的数据写入列表。
  const engine = fields.engines[index]
  editing.value = { index, item: engine ? { ...engine } : { name: '', url: '', icon: 'auto' } }
  validation.value = ''
  void nextTick(() => {
    nameInput.value?.closest('.engine-editor')?.scrollIntoView({ block: 'nearest' })
    nameInput.value?.focus({ preventScroll: true })
  })
}

function cancel() {
  editing.value = undefined
  validation.value = ''
}

function finishEditing() {
  if (!editing.value) return
  if (props.auto && editing.value.index < fields.engines.length && applyEngine()) return
  cancel()
}

async function changeIcon() {
  const file = fileInput.value?.files?.[0], draft = editing.value
  if (!file || !draft) return
  fileInput.value!.value = ''
  reading.value = true
  validation.value = ''
  try {
    draft.item.icon = await readEngineIcon(file)
  } catch {
    validation.value = '请选用不超过 256 KiB 的 PNG、JPEG 或 WebP 图片。'
  } finally {
    reading.value = false
  }
}

function remove(index: number) {
  if (fields.engines.length === 1) return
  cancel()
  fields.engines.splice(index, 1)
  if (fields.defaultEngine === index) fields.defaultEngine = 0
  else if (fields.defaultEngine > index) fields.defaultEngine--
}

function applyEngine() {
  if (!editing.value || reading.value) return false
  const result = buildEngine(editing.value.item)
  if ('error' in result) {
    validation.value = result.error
    return false
  }
  fields.engines[editing.value.index] = result.engine
  cancel()
  return true
}

function save() {
  if (props.disabled || props.stale || reading.value) return
  // 外层确认按钮也提交正在编辑的行，不能无提示丢掉最后一次修改。
  if (editing.value && !applyEngine()) return
  const result = buildSearchDraft(fields)
  validation.value = 'error' in result ? result.error : ''
  if ('draft' in result) emit('save', result.draft)
}

useAutomaticCardDraft(() => props.auto, () => props.disabled || props.stale || reading.value, () => {
  // 已有引擎的有效输入即时预览。新增行须确认加入列表后才进入草稿。
  if (editing.value) {
    if (editing.value.index === fields.engines.length) return { error: '请新增搜索引擎或取消新增。' }
    const engine = buildEngine(editing.value.item)
    if ('error' in engine) return engine
    const engines = fields.engines.map((item, index) => index === editing.value!.index ? engine.engine : item)
    return buildSearchDraft({ ...fields, engines })
  }
  return buildSearchDraft(fields)
}, validation, draft => emit('save', draft), valid => emit('validity', valid))
</script>

<template>
  <form :id="formId" class="search-card-form" method="post" @submit.prevent="save">
    <label class="field">卡片名称
      <input id="card-title" v-model="fields.title" :maxlength="CARD_TITLE_LIMIT * 2" required autofocus autocomplete="off"
        :disabled="disabled" :readonly="stale" />
    </label>
    <fieldset class="engines" :disabled="disabled || stale || reading">
      <legend>搜索引擎</legend>
      <small v-if="guest" class="small-note">发布后访客可见所有引擎地址和图标。请勿填写私人地址或密钥。</small>
      <div v-for="(engine, index) in fields.engines" :key="index" class="engine-row" :class="{ chosen: index === fields.defaultEngine }">
        <label :title="`设为默认引擎：${engine.name}`" @click="editing && editing.index !== index && finishEditing()">
          <input v-model="fields.defaultEngine" type="radio" name="defaultEngine" :value="index" :aria-label="`默认使用${engine.name}`" />
          <SearchEngineIcon :engine="engine" />
          <span>{{ engine.name }}</span>
          <small v-if="index === fields.defaultEngine">默认</small>
        </label>
        <button type="button" class="text-button" :aria-label="`编辑${engine.name}`" :disabled="reading" @click="edit(index)">编辑</button>
        <button v-if="fields.engines.length > 1" type="button" class="text-button" :aria-label="`移除${engine.name}`" @click="remove(index)">移除</button>
      </div>
      <div v-if="editing" class="engine-editor">
        <strong>{{ editing.index === fields.engines.length ? '新增搜索引擎' : '编辑搜索引擎' }}</strong>
        <label class="field">引擎名称
          <input ref="nameInput" v-model="editing.item.name" @keydown.enter.prevent="applyEngine" maxlength="64" autocomplete="off" placeholder="例如：必应" />
        </label>
        <label class="field">搜索地址
          <input v-model="editing.item.url" @keydown.enter.prevent="applyEngine" inputmode="url" autocomplete="off" spellcheck="false" placeholder="https://www.bing.com/search?q={query}" />
          <small>用 {query} 代表关键词，地址以 = 结尾时自动补全。</small>
        </label>
        <div class="icon-actions">
          <SearchEngineIcon :engine="editing.item" />
          <input ref="fileInput" type="file" hidden accept="image/png,image/jpeg,image/webp" @change="changeIcon" />
          <button type="button" class="text-button" @click="fileInput?.click()">{{ editing.item.icon === 'auto' ? '添加图标' : '更换图标' }}</button>
          <button v-if="editing.item.icon !== 'auto'" type="button" class="text-button" @click="editing.item.icon = 'auto'">用首字</button>
        </div>
        <small class="small-note">本地图片，PNG、JPEG 或 WebP，最大 256 KiB。</small>
        <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
        <div class="row-actions">
          <button type="button" class="button tint compact" @click="applyEngine">{{ editing.index === fields.engines.length ? '新增' : auto ? '关闭编辑' : '完成' }}</button>
          <button v-if="!auto || editing.index === fields.engines.length" type="button" class="button compact" @click="cancel">取消编辑</button>
        </div>
      </div>
      <button v-else-if="fields.engines.length < MAX_ENGINES" type="button" class="button compact" @click="edit(fields.engines.length)">＋ 新增搜索引擎</button>
      <small v-else class="small-note">最多添加 {{ MAX_ENGINES }} 个搜索引擎。</small>
    </fieldset>
    <p v-if="validation && !editing" class="form-error" role="alert">{{ validation }}</p>
    <div v-if="preview" class="card-preview" role="group" aria-label="卡片预览">
      <small>卡片预览</small>
      <component :is="preview" :title="fields.title.trim() || definition.name" :variant="fields.style"
        :config="{ engines: fields.engines, defaultEngine: fields.defaultEngine }" :interactive="false" />
    </div>
  </form>
</template>

<style scoped>
.engines, .engine-editor { display: grid; gap: 8px; min-width: 0; margin: 0; padding: 0; border: 0; color: var(--body); font-size: 12px; }
.engines legend { font-weight: 670; padding: 0 0 6px; }
.engine-row, .engine-row label, .icon-actions { display: flex; align-items: center; gap: 9px; min-width: 0; }
.engine-row, .engine-editor { padding: 9px 10px; border: 1px solid var(--line); border-radius: 9px; background: white; }
.engine-row.chosen { border-color: #80b69b; background: #f2faf5; }
.engine-row label { flex: 1; cursor: pointer; font-weight: 650; }
.engine-row label > span:last-of-type { white-space: nowrap; text-overflow: ellipsis; overflow: hidden; }
.engine-row input { margin: 0; accent-color: var(--accent); }
.engine-row small { color: #216049; white-space: nowrap; }
.engine-row button { flex-shrink: 0; font-size: 12px; }
.engine-row button:last-child:not(:only-of-type) { color: var(--muted); }
.engine-editor { background: #f7faf8; }
</style>
