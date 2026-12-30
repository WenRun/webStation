<script setup lang="ts">
import { computed, reactive, watch } from 'vue'
import { buildAppearance, CARD_APPEARANCE_LIMITS, type CardAppearance } from '../cards/appearance'

const props = defineProps<{ initial?: CardAppearance; disabled: boolean }>()
const emit = defineEmits<{ change: [appearance: CardAppearance]; validity: [valid: boolean] }>()

// 属性抽屉按卡片 ID 重建。只复制标量，不能让表单直接修改已保存快照中的嵌套边框。
function values(style?: CardAppearance) {
  // 旧档位转换为等效数值，打开已有卡片时保持原来的显示效果。
  const padding = style?.padding === 'compact' ? [12, 8] : style?.padding === 'wide' ? [24, 20] : undefined
  return {
    opacity: style?.opacity ?? 1,
    backgroundOpacity: style?.backgroundOpacity ?? 1,
    contentScale: style?.contentScale ?? (style?.fontScale === 'small' ? 90 : style?.fontScale === 'large' ? 110 : ''),
    paddingX: style?.paddingX ?? padding?.[0] ?? '',
    paddingY: style?.paddingY ?? padding?.[1] ?? '',
    background: style?.background ?? '',
    color: style?.border?.color ?? '',
    width: style?.border?.width ?? '',
    radius: style?.border?.radius ?? '',
  }
}
const fields = reactive(values(props.initial))
const result = computed(() => buildAppearance({
  opacity: fields.opacity, backgroundOpacity: fields.backgroundOpacity,
  contentScale: fields.contentScale === '' ? undefined : Number(fields.contentScale),
  paddingX: fields.paddingX === '' ? undefined : Number(fields.paddingX),
  paddingY: fields.paddingY === '' ? undefined : Number(fields.paddingY),
  background: fields.background,
  border: {
    color: fields.color,
    width: fields.width === '' ? undefined : Number(fields.width),
    radius: fields.radius === '' ? undefined : Number(fields.radius),
  },
}))
// 仅把合法样式应用到当前卡片草稿。空对象明确清除覆盖，省略 appearance 则表示保留。
watch(result, value => {
  emit('validity', 'appearance' in value)
  if ('appearance' in value) emit('change', value.appearance)
})

// 百分比输入与滑块共享同一数值。输入越界时保留上次有效值，失焦恢复显示。
function setPercent(event: Event, key: 'opacity' | 'backgroundOpacity') {
  const input = event.target as HTMLInputElement
  const min = key === 'opacity' ? 30 : 0
  const value = input.valueAsNumber
  if (Number.isFinite(value) && value >= min && value <= 100) fields[key] = Math.round(value) / 100
}
function syncPercent(event: Event, key: 'opacity' | 'backgroundOpacity') {
  ;(event.target as HTMLInputElement).value = String(Math.round(fields[key] * 100))
}
</script>

<template>
  <form id="inspector-style-form" @submit.prevent @reset.prevent="Object.assign(fields, values())">
    <fieldset class="inspector-style" :disabled="disabled">
      <section class="style-group" aria-labelledby="style-opacity-heading">
        <h3 id="style-opacity-heading">透明度</h3>
        <div v-for="item in ([{ key: 'opacity', label: '卡片透明度', min: 30 }, { key: 'backgroundOpacity', label: '背景透明度', min: 0 }] as const)" :key="item.key" class="slider-setting">
          <div class="setting-row">
            <label :for="'style-' + item.key">{{ item.label }}</label>
            <div class="number-unit"><input type="number" :aria-label="item.label + '百分比'" :min="item.min" max="100" step="1"
              :value="Math.round(fields[item.key] * 100)" @input="setPercent($event, item.key)" @change="syncPercent($event, item.key)" /><span>%</span></div>
          </div>
          <input :id="'style-' + item.key" v-model.number="fields[item.key]" type="range" :min="item.min / 100" max="1" step="0.01" />
        </div>
      </section>
      <section class="style-group" aria-labelledby="style-layout-heading">
        <h3 id="style-layout-heading">内容布局</h3>
        <div class="setting-row">
          <label for="style-scale">内容缩放</label>
          <div class="scale-control"><button v-if="fields.contentScale !== ''" class="text-button reset-link" type="button" @click="fields.contentScale = ''">默认</button>
            <div class="number-unit"><input id="style-scale" v-model.number="fields.contentScale" type="number" min="50" max="150" step="1" placeholder="100" /><span>%</span></div>
          </div>
        </div>
        <div class="setting-row"><span>内边距</span><button class="text-button reset-link" type="button" @click="fields.paddingX = ''; fields.paddingY = ''">跟随组件</button></div>
        <div class="inspector-grid">
          <label class="field">左右
            <div class="number-unit"><input v-model.number="fields.paddingX" type="number" min="0" :max="CARD_APPEARANCE_LIMITS.maxPadding" step="1" placeholder="默认" /><span>px</span></div>
          </label>
          <label class="field">上下
            <div class="number-unit"><input v-model.number="fields.paddingY" type="number" min="0" :max="CARD_APPEARANCE_LIMITS.maxPadding" step="1" placeholder="默认" /><span>px</span></div>
          </label>
        </div>
      </section>
      <section class="style-group" aria-labelledby="style-surface-heading">
        <h3 id="style-surface-heading">背景与边框</h3>
        <div v-for="key in (['background', 'color'] as const)" :key="key" class="setting-row">
          <label :for="'style-color-' + key">{{ key === 'background' ? '背景色' : '边框色' }}</label>
          <div class="color-setting">
            <input :id="'style-color-' + key" type="color" :disabled="key === 'color' && fields.width === 0"
              :value="fields[key] || (key === 'background' ? '#ffffff' : '#dfe9e1')"
              @input="fields[key] = ($event.target as HTMLInputElement).value" />
            <span v-if="fields[key]" class="color-value">{{ fields[key] }}</span>
            <button v-if="fields[key]" class="text-button reset-link" type="button" @click="fields[key] = ''">恢复默认</button>
            <span v-else class="default-label">跟随组件</span>
          </div>
        </div>
        <div class="inspector-grid">
          <label class="field">边框宽度
            <div class="number-unit"><input v-model.number="fields.width" type="number" min="0" :max="CARD_APPEARANCE_LIMITS.maxBorderWidth" step="1" placeholder="默认" /><span>px</span></div>
          </label>
          <label class="field">圆角
            <div class="number-unit"><input v-model.number="fields.radius" type="number" min="0" :max="CARD_APPEARANCE_LIMITS.maxBorderRadius" step="1" placeholder="默认" /><span>px</span></div>
          </label>
        </div>
      </section>
      <p v-if="'error' in result" class="form-error" role="alert">{{ result.error }} 当前草稿保留上次有效样式。</p>
    </fieldset>
  </form>
</template>

<style scoped>
.style-group { display: grid; gap: 9px; min-width: 0; }
.style-group + .style-group { padding-top: 13px; border-top: 1px solid var(--line); }
.style-group h3 { margin: 0 0 1px; font-size: 13px; color: var(--ink); font-weight: 740; }
.slider-setting { display: grid; gap: 2px; }
.setting-row, .color-setting, .scale-control { display: flex; align-items: center; gap: 8px; min-width: 0; }
.setting-row { justify-content: space-between; color: var(--body); font-size: 12px; font-weight: 670; }
.number-unit { display: flex; align-items: center; gap: 4px; min-width: 0; color: var(--muted); font-size: 12px; font-weight: 500; }
.number-unit input { width: 100%; min-width: 0; min-height: 32px; border: 1px solid var(--line); border-radius: 7px; padding: 4px 7px; background: #fff; color: var(--ink); }
.setting-row .number-unit { width: 86px; }
.number-unit span { flex: none; }
.color-setting input[type='color'] { width: 32px; height: 27px; padding: 2px; border: 1px solid var(--line); border-radius: 6px; background: #fff; cursor: pointer; }
.default-label { color: var(--muted); font-size: 11px; font-weight: 500; }
.color-value { color: var(--muted); font-size: 11px; font-variant-numeric: tabular-nums; font-weight: 500; }
.reset-link { font-size: 11px; min-height: 24px; }
</style>
