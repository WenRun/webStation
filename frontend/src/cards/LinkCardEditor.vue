<script setup lang="ts">
import { reactive, ref, type Component } from 'vue'
import type { CardDraft, CardTemplate } from '../app/api'
import { buildLinkDraft, CARD_TITLE_LIMIT, LINK_URL_LIMIT } from './linkDraft'

const props = defineProps<{ definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; formId: string }>()
const emit = defineEmits<{ save: [draft: CardDraft] }>()
const text = (value: unknown) => typeof value === 'string' ? value : ''
const fields = reactive({
  title: props.initial.title,
  style: props.initial.style,
  lanUrl: text(props.initial.config.lanUrl),
  wanUrl: text(props.initial.config.wanUrl),
})
const validation = ref('')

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
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>样式</legend>
      <div class="card-style-options">
        <label v-for="option in definition.styles" :key="option.id">
          <input v-model="fields.style" type="radio" :value="option.id" />
          <span class="card-swatch" :class="`swatch-${option.id}`">{{ option.label }}</span>
        </label>
      </div>
    </fieldset>
    <div class="form-pair">
      <label class="field">内网地址
        <input id="card-lan-url" v-model="fields.lanUrl" inputmode="url" :maxlength="LINK_URL_LIMIT * 2" autocomplete="off"
          spellcheck="false" :disabled="disabled" :readonly="stale" aria-describedby="card-url-hint" />
      </label>
      <label class="field">外网地址
        <input id="card-wan-url" v-model="fields.wanUrl" inputmode="url" :maxlength="LINK_URL_LIMIT * 2" autocomplete="off"
          spellcheck="false" :disabled="disabled" :readonly="stale" aria-describedby="card-url-hint" />
      </label>
    </div>
    <small id="card-url-hint" class="small-note">至少填写一项 HTTP(S) 地址，不含用户名或密码，例如 https://example.com/help。</small>
    <slot name="platform-options" />
    <div v-if="preview" class="card-preview" role="group" aria-label="样式预览">
      <small>样式预览（不访问链接）</small>
      <component :is="preview" :title="fields.title.trim() || definition.name" :variant="fields.style" />
    </div>
    <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
  </form>
</template>
