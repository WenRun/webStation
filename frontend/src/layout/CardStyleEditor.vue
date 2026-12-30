<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
import { buildAppearance, CARD_APPEARANCE_LIMITS, type CardAppearance } from '../cards/appearance'

const props = defineProps<{ initial?: CardAppearance; disabled: boolean }>()
const emit = defineEmits<{ change: [appearance: CardAppearance] }>()

// 属性抽屉按卡片 ID 重建。只复制标量，不能让表单直接修改已保存快照中的嵌套边框。
function values(style?: CardAppearance) {
  return {
    opacity: style?.opacity ?? 1,
    fontScale: style?.fontScale ?? 'standard',
    padding: style?.padding ?? 'standard',
    background: style?.background ?? '',
    color: style?.border?.color ?? '',
    width: style?.border?.width ?? '',
    radius: style?.border?.radius ?? '',
  }
}
const fields = reactive(values(props.initial))
const result = computed(() => buildAppearance({
  opacity: fields.opacity, fontScale: fields.fontScale, padding: fields.padding,
  background: fields.background,
  border: {
    color: fields.color,
    width: fields.width === '' ? undefined : Number(fields.width),
    radius: fields.radius === '' ? undefined : Number(fields.radius),
  },
}))
// 仅把合法样式应用到当前卡片草稿。空对象明确清除覆盖，省略 appearance 则表示保留。
watch(result, value => {
  if ('appearance' in value) emit('change', value.appearance)
})
const groups = [
  { key: 'fontScale', label: '内容缩放', options: [['small', '缩小'], ['standard', '标准'], ['large', '放大']] },
  { key: 'padding', label: '内边距', options: [['compact', '紧凑'], ['standard', '标准'], ['wide', '宽松']] },
] as const
</script>

<template>
  <form id="inspector-style-form" @submit.prevent @reset.prevent="Object.assign(fields, values())">
    <fieldset class="inspector-style" :disabled="disabled">
      <label class="field">透明度 {{ Math.round(fields.opacity * 100) }}%
        <input v-model.number="fields.opacity" type="range" :min="CARD_APPEARANCE_LIMITS.minOpacity" max="1" step="0.01" />
      </label>
      <fieldset v-for="group in groups" :key="group.key" class="card-styles">
        <legend>{{ group.label }}</legend>
        <div class="card-style-options">
          <label v-for="[value, label] in group.options" :key="value">
            <input v-model="fields[group.key]" type="radio" :name="group.key" :value="value" />
            <span class="card-swatch swatch-format">{{ label }}</span>
          </label>
        </div>
      </fieldset>
      <div v-for="key in (['background', 'color'] as const)" :key="key" class="appearance-inline">
        <label>{{ key === 'background' ? '背景色' : '边框色' }}
          <input type="color" :value="fields[key] || (key === 'background' ? '#ffffff' : '#dfe9e1')"
            @input="fields[key] = ($event.target as HTMLInputElement).value" />
        </label>
        <button v-if="fields[key]" class="text-button" type="button" @click="fields[key] = ''">清除</button>
        <span v-else class="small-note">跟随平台</span>
      </div>
      <div class="inspector-grid">
        <label class="field">边框宽度 (px)
          <input v-model.number="fields.width" type="number" min="0" :max="CARD_APPEARANCE_LIMITS.maxBorderWidth" placeholder="跟随平台" />
        </label>
        <label class="field">圆角 (px)
          <input v-model.number="fields.radius" type="number" min="0" :max="CARD_APPEARANCE_LIMITS.maxBorderRadius" placeholder="跟随平台" />
        </label>
      </div>
      <p v-if="'error' in result" class="form-error" role="alert">{{ result.error }} 当前草稿保留上次有效样式。</p>
    </fieldset>
  </form>
</template>
