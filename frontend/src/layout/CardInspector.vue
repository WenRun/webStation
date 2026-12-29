<script setup lang="ts">
import { computed, reactive, ref, watch, type Component } from 'vue'
import type { CardAppearance, CardDraft, CardTemplate, GridPosition, GridRect, SavedCard } from '../app/api'
import { buildAppearance, CARD_APPEARANCE_LIMITS, type FontScaleTier, type PaddingTier } from '../cards/appearance'
import CardPublication from '../cards/CardPublication.vue'
import StationIcon from '../app/StationIcon.vue'
import { typeIcon } from '../app/icons'

// 卡片属性抽屉的内容：配置页签承载位置尺寸、卡片设置表单与发布开关，
// 样式页签承载本人外观定制。所有修改都只写草稿，保存布局后才生效。
const props = defineProps<{
  card: SavedCard
  position: GridPosition
  template?: CardTemplate
  editor?: Component
  preview?: Component
  canPublish: boolean
  savedPublication: string
  disabled: boolean
}>()
const emit = defineEmits<{
  geometry: [rect: GridRect]
  details: [draft: CardDraft]
  publication: [value: boolean]
  appearance: [value: CardAppearance]
  pending: [value: boolean]
  remove: []
}>()

const tab = ref<'config' | 'style'>('config')
// 卡面信息展示平台样式的中文标签，与编辑弹窗一致。
const styleLabel = computed(() =>
  props.template?.styles.find(style => style.id === props.card.style)?.label ?? props.card.style)

// ---------- 配置页签：位置尺寸 ----------
const coordinates = reactive<{ [Key in keyof GridRect]: number | string }>({ x: '', y: '', w: '', h: '' })
const coordinateFields = [
  { key: 'x', label: '起始列' }, { key: 'y', label: '起始行' }, { key: 'w', label: '宽 · 列数' }, { key: 'h', label: '高 · 行数' },
] as const
const geometryDirty = computed(() => {
  const p = props.position
  return coordinates.x !== p.x + 1 || coordinates.y !== p.y + 1 || coordinates.w !== p.w || coordinates.h !== p.h
})
watch(() => props.position, resetCoordinates, { immediate: true })
function resetCoordinates() {
  const p = props.position
  Object.assign(coordinates, { x: p.x + 1, y: p.y + 1, w: p.w, h: p.h })
}
watch(geometryDirty, value => emit('pending', value))
function applyGeometry() {
  const { x, y, w, h } = coordinates
  if ([x, y, w, h].some(value => typeof value !== 'number' || !Number.isSafeInteger(value))) return
  emit('geometry', { x: Number(x) - 1, y: Number(y) - 1, w: Number(w), h: Number(h) })
}

// ---------- 配置页签：卡片设置表单 ----------
// 组件版本不一致时表单整体不可编辑，与数据管理页的守卫一致。
const versionOk = computed(() => !!props.template && props.card.configVersion === props.template.configVersion)

// ---------- 样式页签：外观定制 ----------
const fields = reactive<{
  opacity: number; fontScale: FontScaleTier; padding: PaddingTier
  background: string; borderColor: string; borderWidth: number | ''; borderRadius: number | ''
}>({ opacity: 1, fontScale: 'standard', padding: 'standard', background: '', borderColor: '', borderWidth: '', borderRadius: '' })
// 只在切换选中卡片时重置；编辑产生的卡片对象更新与表单值一致，不会打断输入。
watch(() => props.card.id, resetAppearance, { immediate: true })
function resetAppearance() {
  const appearance = props.card.appearance
  fields.opacity = typeof appearance?.opacity === 'number' ? appearance.opacity : 1
  fields.fontScale = appearance?.fontScale ?? 'standard'
  fields.padding = appearance?.padding ?? 'standard'
  fields.background = appearance?.background ?? ''
  fields.borderColor = appearance?.border?.color ?? ''
  fields.borderWidth = appearance?.border?.width ?? ''
  fields.borderRadius = appearance?.border?.radius ?? ''
}
function clearBackground() { fields.background = ''; pushAppearance() }
function clearBorderColor() { fields.borderColor = ''; pushAppearance() }
function clearBorder() { fields.borderColor = ''; fields.borderWidth = ''; fields.borderRadius = ''; pushAppearance() }
// 恢复默认 = 清空全部覆盖回到平台样式；不是把表单重置回卡片当前值。
function resetAll() {
  fields.opacity = 1
  fields.fontScale = 'standard'
  fields.padding = 'standard'
  fields.background = ''
  fields.borderColor = ''
  fields.borderWidth = ''
  fields.borderRadius = ''
  pushAppearance()
}
const appearanceError = ref('')
function pushAppearance() {
  const result = buildAppearance({
    opacity: fields.opacity,
    fontScale: fields.fontScale,
    padding: fields.padding,
    background: fields.background,
    border: fields.borderColor === '' && fields.borderWidth === '' && fields.borderRadius === ''
      ? undefined
      : { color: fields.borderColor || undefined, width: fields.borderWidth === '' ? undefined : Number(fields.borderWidth), radius: fields.borderRadius === '' ? undefined : Number(fields.borderRadius) },
  })
  appearanceError.value = 'error' in result ? result.error : ''
  if ('appearance' in result) emit('appearance', result.appearance)
}
const fontOptions = [
  { value: 'small', label: '缩小' }, { value: 'standard', label: '标准' }, { value: 'large', label: '放大' },
] as const
const paddingOptions = [
  { value: 'compact', label: '紧凑' }, { value: 'standard', label: '标准' }, { value: 'wide', label: '宽松' },
] as const
</script>

<template>
  <div class="inspector-inner">
    <div class="inspector-title"><StationIcon :name="typeIcon(template?.icon)" /><strong>{{ card.title }}</strong></div>
    <p class="small-note">{{ template?.name ?? card.type }} · {{ styleLabel }}</p>

    <div class="inspector-tabs" role="tablist" aria-label="卡片属性页签">
      <button type="button" role="tab" :aria-selected="tab === 'config'" :class="{ active: tab === 'config' }" @click="tab = 'config'">配置</button>
      <button type="button" role="tab" :aria-selected="tab === 'style'" :class="{ active: tab === 'style' }" @click="tab = 'style'">样式</button>
    </div>

    <div v-show="tab === 'config'" role="tabpanel" aria-label="卡片配置">
      <form id="inspector-geometry-form" class="geometry-form" novalidate @submit.prevent="applyGeometry">
        <div class="inspector-grid">
          <label v-for="field in coordinateFields" :key="field.key" class="field" :for="`pos-${field.key}`">{{ field.label }}
            <input :id="`pos-${field.key}`" v-model.number="coordinates[field.key]" type="number" step="1" min="1"
              :max="field.key === 'x' || field.key === 'w' ? 24 : undefined" :disabled="disabled" />
          </label>
        </div>
        <button class="button tint compact block" type="submit" :disabled="disabled || !geometryDirty">应用位置尺寸</button>
        <button v-if="geometryDirty" class="text-button" type="button" :disabled="disabled" @click="resetCoordinates">取消坐标修改</button>
      </form>
      <p class="small-note">位置从 1 起算。可用这些数值代替拖拽。</p>

      <template v-if="editor">
        <template v-if="versionOk">
          <component
            :is="editor" :definition="template" :initial="card" :preview="preview"
            form-id="inspector-card-form" :disabled="disabled" :stale="false" @save="emit('details', $event)"
          />
          <button class="button tint compact block" type="submit" form="inspector-card-form" :disabled="disabled">应用到草稿</button>
        </template>
        <p v-else class="form-error" role="alert">当前组件版本不能编辑这张卡片。</p>
      </template>

      <template v-if="canPublish">
        <p class="small-note">已保存状态：{{ savedPublication }}</p>
        <CardPublication :model-value="card.isPublic" :disabled="disabled" :type="card.type" draft @update:model-value="emit('publication', $event)" />
      </template>
    </div>

    <div v-show="tab === 'style'" role="tabpanel" aria-label="卡片样式">
      <label class="field">透明度
        <input v-model.number="fields.opacity" type="range" :min="CARD_APPEARANCE_LIMITS.minOpacity" max="1" step="0.05"
          :disabled="disabled" @input="pushAppearance" />
        <small>当前 {{ Math.round(fields.opacity * 100) }}%</small>
      </label>
      <fieldset class="card-styles" :disabled="disabled">
        <legend>内容缩放</legend>
        <div class="card-style-options">
          <label v-for="option in fontOptions" :key="option.value">
            <input v-model="fields.fontScale" type="radio" :value="option.value" @change="pushAppearance" />
            <span class="card-swatch swatch-format">{{ option.label }}</span>
          </label>
        </div>
        <small class="small-note">缩小或放大卡片内的文字与内容。</small>
      </fieldset>
      <fieldset class="card-styles" :disabled="disabled">
        <legend>内边距</legend>
        <div class="card-style-options">
          <label v-for="option in paddingOptions" :key="option.value">
            <input v-model="fields.padding" type="radio" :value="option.value" @change="pushAppearance" />
            <span class="card-swatch swatch-format">{{ option.label }}</span>
          </label>
        </div>
      </fieldset>
      <fieldset class="card-styles" :disabled="disabled">
        <legend>背景色</legend>
        <div class="appearance-inline">
          <input type="color" :value="fields.background || '#ffffff'" :disabled="disabled"
            @input="fields.background = ($event.target as HTMLInputElement).value; pushAppearance()" />
          <button v-if="fields.background" class="text-button" type="button" :disabled="disabled" @click="clearBackground">恢复平台背景</button>
        </div>
      </fieldset>
      <fieldset class="card-styles" :disabled="disabled">
        <legend>边框</legend>
        <div class="appearance-inline">
          <input type="color" :value="fields.borderColor || '#dfe9e1'" :disabled="disabled"
            @input="fields.borderColor = ($event.target as HTMLInputElement).value; pushAppearance()" />
          <button v-if="fields.borderColor" class="text-button" type="button" :disabled="disabled" @click="clearBorderColor">清除颜色</button>
        </div>
        <div class="inspector-grid">
          <label class="field">宽度 px
            <input v-model.number="fields.borderWidth" type="number" min="0"
              :max="CARD_APPEARANCE_LIMITS.maxBorderWidth" step="1" placeholder="平台" :disabled="disabled" @input="pushAppearance" />
          </label>
          <label class="field">圆角 px
            <input v-model.number="fields.borderRadius" type="number" min="0"
              :max="CARD_APPEARANCE_LIMITS.maxBorderRadius" step="1" placeholder="平台" :disabled="disabled" @input="pushAppearance" />
          </label>
        </div>
        <button v-if="fields.borderColor !== '' || fields.borderWidth !== '' || fields.borderRadius !== ''"
          class="text-button" type="button" :disabled="disabled" @click="clearBorder">恢复平台边框</button>
      </fieldset>
      <p v-if="appearanceError" class="form-error" role="alert">{{ appearanceError }}</p>
      <button class="button subtle compact block" type="button" :disabled="disabled" @click="resetAll">恢复默认</button>
      <p class="small-note">定制仅在本人的首页与画布生效；访客看到的公共卡片保持平台样式。</p>
    </div>

    <button class="button danger compact block" type="button" :disabled="disabled" @click="emit('remove')">移出布局</button>
  </div>
</template>
