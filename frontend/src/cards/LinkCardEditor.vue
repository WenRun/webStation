<script setup lang="ts">
import { onMounted, reactive, ref, type Component } from 'vue'
import type { CardDraft, CardTemplate } from '../app/api'
import { buildLinkDraft, CARD_TITLE_LIMIT, LINK_URL_LIMIT } from './linkDraft'

const props = defineProps<{ definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; submitLabel?: string }>()
const emit = defineEmits<{ save: [draft: CardDraft] }>()
const text = (value: unknown) => typeof value === 'string' ? value : ''
const fields = reactive({
  title: props.initial.title,
  style: props.initial.style,
  lanUrl: text(props.initial.config.lanUrl),
  wanUrl: text(props.initial.config.wanUrl),
})
const validation = ref('')
const titleInput = ref<HTMLInputElement>()
onMounted(() => titleInput.value?.focus())

function save() {
  if (props.disabled || props.stale) return
  const result = buildLinkDraft(fields)
  validation.value = 'error' in result ? result.error : ''
  if ('draft' in result) emit('save', result.draft)
}
</script>

<template>
  <form class="login-form link-form" method="post" @submit.prevent="save">
    <label for="card-title">卡片名称</label>
    <input id="card-title" ref="titleInput" v-model="fields.title" :maxlength="CARD_TITLE_LIMIT * 2" required
      autocomplete="off" :disabled="disabled" :readonly="stale" aria-describedby="card-title-hint" />
    <small id="card-title-hint">最多 {{ CARD_TITLE_LIMIT }} 个字符。</small>
    <label for="card-style">样式</label>
    <select id="card-style" v-model="fields.style" :disabled="disabled || stale">
      <option v-for="option in definition.styles" :key="option.id" :value="option.id">{{ option.label }}</option>
    </select>
    <label for="card-lan-url">内网地址</label>
    <input id="card-lan-url" v-model="fields.lanUrl" inputmode="url" :maxlength="LINK_URL_LIMIT * 2" autocomplete="off"
      spellcheck="false" :disabled="disabled" :readonly="stale" aria-describedby="card-url-hint" />
    <label for="card-wan-url">外网地址</label>
    <input id="card-wan-url" v-model="fields.wanUrl" inputmode="url" :maxlength="LINK_URL_LIMIT * 2" autocomplete="off"
      spellcheck="false" :disabled="disabled" :readonly="stale" aria-describedby="card-url-hint" />
    <small id="card-url-hint">至少填写一项 HTTP(S) 地址，不含用户名或密码，例如 https://example.com/help。</small>
    <slot name="platform-options" />
    <div v-if="preview" class="link-preview" role="group" aria-label="样式预览">
      <small>样式预览（不访问链接）</small>
      <component :is="preview" :title="fields.title.trim() || definition.name" :variant="fields.style" />
    </div>
    <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
    <button class="outline-link" type="submit" :disabled="disabled || stale">{{ submitLabel ?? '保存卡片' }}</button>
  </form>
</template>

<style scoped>
.link-form { max-width: 54ch; }
.link-form select { width: 100%; min-height: 42px; border: 1px solid var(--border); border-radius: 8px; padding: 6px 8px; font: inherit; }
.link-preview { min-width: 0; display: grid; gap: 4px; margin-top: 4px; }
</style>
