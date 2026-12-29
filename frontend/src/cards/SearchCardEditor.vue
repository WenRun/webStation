<script setup lang="ts">
import { computed, reactive, ref, type Component } from 'vue'
import type { CardDraft, CardTemplate } from '../app/api'
import { CARD_TITLE_LIMIT } from './linkDraft'
import { DEFAULT_SEARCH_ENGINE, SEARCH_ENGINES } from './searchNavigate'
import { buildSearchDraft } from './searchDraft'

const props = defineProps<{ definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; formId: string }>()
const emit = defineEmits<{ save: [draft: CardDraft] }>()

const text = (value: unknown) => typeof value === 'string' ? value : ''
const fields = reactive({
  title: props.initial.title,
  style: props.initial.style,
  engine: SEARCH_ENGINES.some(engine => engine.id === text(props.initial.config.engine))
    ? text(props.initial.config.engine)
    : DEFAULT_SEARCH_ENGINE,
})
const validation = ref('')

// 预览配置与 buildSearchDraft 同规则：只携带引擎选择。
const previewConfig = computed(() => ({ engine: fields.engine }))

function save() {
  if (props.disabled || props.stale) return
  const result = buildSearchDraft(fields)
  validation.value = 'error' in result ? result.error : ''
  if ('draft' in result) emit('save', result.draft)
}
</script>

<template>
  <!-- 表单本身不渲染提交按钮：外层把它放在弹窗底栏，并通过 form 属性关联到这里，回车同样可以提交。 -->
  <form :id="formId" class="search-card-form" method="post" @submit.prevent="save">
    <label class="field">卡片名称
      <input id="card-title" v-model="fields.title" :maxlength="CARD_TITLE_LIMIT * 2" required autofocus autocomplete="off"
        :disabled="disabled" :readonly="stale" aria-describedby="card-title-hint" />
      <small id="card-title-hint">最多 {{ CARD_TITLE_LIMIT }} 个字符。</small>
    </label>
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>卡片样式</legend>
      <div class="card-style-options">
        <label v-for="option in definition.styles" :key="option.id">
          <input v-model="fields.style" type="radio" :value="option.id" />
          <span class="card-swatch" :class="`swatch-${option.id}`">{{ option.label }}</span>
        </label>
      </div>
    </fieldset>
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>搜索引擎</legend>
      <div class="card-style-options">
        <label v-for="engine in SEARCH_ENGINES" :key="engine.id">
          <input v-model="fields.engine" type="radio" :value="engine.id" />
          <span class="card-swatch swatch-format">{{ engine.name }}</span>
        </label>
      </div>
      <small class="small-note">关键词与网址直达都在浏览器端提交给所选引擎，不经过本站服务器。</small>
    </fieldset>
    <slot name="platform-options" />
    <div v-if="preview" class="card-preview" role="group" aria-label="样式预览">
      <small>样式预览（预览内不执行跳转）</small>
      <component :is="preview" :title="fields.title.trim() || definition.name" :variant="fields.style" :config="previewConfig" :interactive="false" />
    </div>
    <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
  </form>
</template>
