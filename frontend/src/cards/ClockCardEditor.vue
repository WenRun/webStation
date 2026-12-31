<script setup lang="ts">
import { computed, reactive, ref, type Component } from 'vue'
import type { CardDraft, CardTemplate } from '../app/api'
import { DEFAULT_CITY_IDS, WORLD_CITIES } from './clockTime'
import { CARD_TITLE_LIMIT } from './linkDraft'
import { buildClockDraft, MAX_CLOCK_CITIES } from './clockDraft'
import { useAutomaticCardDraft } from './useAutomaticCardDraft'

const props = defineProps<{ guest?: boolean; auto?: boolean; definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; formId: string }>()
const emit = defineEmits<{ save: [draft: CardDraft]; validity: [valid: boolean] }>()

const text = (value: unknown) => typeof value === 'string' ? value : ''
const initialCities = Array.isArray(props.initial.config.cities)
  ? [...new Set(props.initial.config.cities.filter((id): id is string => typeof id === 'string'))]
    .filter(id => WORLD_CITIES.some(city => city.id === id)).slice(0, MAX_CLOCK_CITIES)
  : []
const fields = reactive({
  title: props.initial.title,
  style: props.initial.style,
  format: text(props.initial.config.format) === '12' ? '12' : '24',
  // 世界时钟缺省勾选设计稿三城，其他模板样式不使用该值。
  cities: initialCities.length > 0 ? initialCities : [...DEFAULT_CITY_IDS],
})
const validation = ref('')
useAutomaticCardDraft(() => props.auto, () => props.disabled || props.stale, () => buildClockDraft(fields), validation,
  draft => emit('save', draft), valid => emit('validity', valid))

const hasFormatSetting = computed(() => ['digital', 'flip', 'calendar', 'aurora'].includes(fields.style))
const isWorld = computed(() => fields.style === 'world')
const isAnalog = computed(() => fields.style === 'analog')
const cityLimitReached = computed(() => fields.cities.length >= MAX_CLOCK_CITIES)

// 预览配置与 buildClockDraft 同规则：只携带当前样式相关的设置。
const previewConfig = computed(() => {
  if (isWorld.value) return { cities: [...fields.cities] }
  if (hasFormatSetting.value) return { format: fields.format }
  return {}
})

function save() {
  if (props.disabled || props.stale) return
  const result = buildClockDraft(fields)
  validation.value = 'error' in result ? result.error : ''
  if ('draft' in result) emit('save', result.draft)
}
</script>

<template>
  <!-- 表单本身不渲染提交按钮：外层把它放在弹窗底栏，并通过 form 属性关联到这里，回车同样可以提交。 -->
  <form :id="formId" class="clock-form" method="post" @submit.prevent="save">
    <label class="field">卡片名称
      <input id="card-title" v-model="fields.title" :maxlength="CARD_TITLE_LIMIT * 2" required autofocus autocomplete="off"
        :disabled="disabled" :readonly="stale" aria-describedby="card-title-hint" />
      <small id="card-title-hint">最多 {{ CARD_TITLE_LIMIT }} 个字符。</small>
    </label>
    <!-- 类型沿用组件库定义；默认选中目录值，每张卡独立保存，切换后显示对应设置。 -->
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>时钟类型</legend>
      <div class="card-style-options">
        <label v-for="option in definition.styles" :key="option.id">
          <input v-model="fields.style" type="radio" :value="option.id" />
          <span class="card-swatch">{{ option.label }}</span>
        </label>
      </div>
    </fieldset>
    <fieldset v-if="hasFormatSetting" class="card-styles" :disabled="disabled || stale">
      <legend>时间格式</legend>
      <div class="card-style-options">
        <label>
          <input v-model="fields.format" type="radio" value="24" />
          <span class="card-swatch swatch-format">24 小时制</span>
        </label>
        <label>
          <input v-model="fields.format" type="radio" value="12" />
          <span class="card-swatch swatch-format">12 小时制</span>
        </label>
      </div>
      <small class="small-note">12 小时制会在时间旁标注上午、下午。</small>
    </fieldset>
    <fieldset v-else-if="isWorld" class="card-styles" :disabled="disabled || stale">
      <legend>世界城市</legend>
      <div class="clock-city-options">
        <label v-for="city in WORLD_CITIES" :key="city.id" class="clock-city-option">
          <input v-model="fields.cities" type="checkbox" :value="city.id"
            :disabled="cityLimitReached && !fields.cities.includes(city.id)" />
          <span>{{ city.name }}</span><small>{{ city.subtitle }}</small>
        </label>
      </div>
      <small class="small-note">最多选择 {{ MAX_CLOCK_CITIES }} 个城市，按勾选顺序显示。</small>
    </fieldset>
    <p v-else-if="isAnalog" class="small-note">经典指针没有额外设置项。</p>
    <div v-if="preview" class="card-preview" role="group" aria-label="卡片预览">
      <small>卡片预览（实时走时）</small>
      <component :is="preview" :title="fields.title.trim() || definition.name" :variant="fields.style" :config="previewConfig" />
    </div>
    <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
  </form>
</template>
