<script setup lang="ts">
import { reactive, ref, type Component } from 'vue'
import type { CardDraft, CardTemplate } from '../app/api'
import { buildLinkDraft, CARD_TITLE_LIMIT, LINK_URL_LIMIT } from './linkDraft'
import { useAutomaticCardDraft } from './useAutomaticCardDraft'

const props = defineProps<{ guest?: boolean; auto?: boolean; definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; formId: string }>()
const emit = defineEmits<{ save: [draft: CardDraft]; validity: [valid: boolean] }>()
const text = (value: unknown) => typeof value === 'string' ? value : ''
const fields = reactive({
  title: props.initial.title,
  style: props.initial.style,
  lanUrl: text(props.initial.config.lanUrl),
  wanUrl: text(props.initial.config.wanUrl),
})
const validation = ref('')
useAutomaticCardDraft(() => props.auto, () => props.disabled || props.stale, () => buildLinkDraft(fields), validation,
  draft => emit('save', draft), valid => emit('validity', valid))

function save() {
  if (props.disabled || props.stale) return
  const result = buildLinkDraft(fields)
  validation.value = 'error' in result ? result.error : ''
  if ('draft' in result) emit('save', result.draft)
}
</script>

<template>
  <!-- 表单本身不渲染提交按钮：外层把它放在弹窗底栏，并通过 form 属性关联到这里，回车同样可以提交。 -->
  <form :id="formId" class="link-form" method="post" @submit.prevent="save">
    <label class="field">卡片名称
      <input id="card-title" v-model="fields.title" :maxlength="CARD_TITLE_LIMIT * 2" required autofocus autocomplete="off"
        :disabled="disabled" :readonly="stale" aria-describedby="card-title-hint" />
      <small id="card-title-hint">最多 {{ CARD_TITLE_LIMIT }} 个字符。</small>
    </label>
    <div :class="{ 'form-pair': !guest }">
      <label v-if="!guest" class="field">内网地址
        <input id="card-lan-url" v-model="fields.lanUrl" inputmode="url" :maxlength="LINK_URL_LIMIT * 2" autocomplete="off"
          spellcheck="false" :disabled="disabled" :readonly="stale" aria-describedby="card-url-hint" />
      </label>
      <label class="field">外网地址
        <input id="card-wan-url" :required="guest" v-model="fields.wanUrl" inputmode="url" :maxlength="LINK_URL_LIMIT * 2" autocomplete="off"
          spellcheck="false" :disabled="disabled" :readonly="stale" aria-describedby="card-url-hint" />
      </label>
    </div>
    <small id="card-url-hint" class="small-note">{{ guest ? '请填写可公开的 HTTP(S) 外网地址' : '至少填写一项 HTTP(S) 地址' }}，不含用户名或密码，例如 https://example.com/help。</small>
    <div v-if="preview" class="card-preview" role="group" aria-label="卡片预览">
      <small>卡片预览（不访问链接）</small>
      <component :is="preview" :title="fields.title.trim() || definition.name" :variant="fields.style" />
    </div>
    <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
  </form>
</template>
