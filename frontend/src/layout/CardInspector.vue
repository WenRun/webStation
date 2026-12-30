<script setup lang="ts">
import { computed, ref, type Component } from 'vue'
import type { CardAppearance, CardDraft, CardTemplate, SavedCard } from '../app/api'
import StationIcon from '../app/StationIcon.vue'
import { typeIcon } from '../app/icons'
import CardStyleEditor from './CardStyleEditor.vue'

const tabs = [{ key: 'config', label: '配置' }, { key: 'style', label: '样式' }] as const
const tab = ref<typeof tabs[number]['key']>('config')
function selectTab(key: typeof tab.value) {
  tab.value = key
  document.getElementById('inspector-tab-' + key)?.focus()
}

const props = defineProps<{
  guest?: boolean
  card: SavedCard
  template?: CardTemplate
  editor?: Component
  preview?: Component
  disabled: boolean
}>()
const emit = defineEmits<{ details: [draft: CardDraft]; appearance: [style: CardAppearance]; remove: [] }>()
const editable = computed(() => props.editor && props.template && props.card.configVersion === props.template.configVersion)
</script>

<template>
  <div class="inspector-inner">
    <div class="inspector-title"><StationIcon :name="typeIcon(template?.icon)" />{{ template?.name ?? card.type }}</div>
    <div class="inspector-tabs" role="tablist" aria-label="卡片属性页签"
      @keydown.left.right.prevent="selectTab(tab === 'config' ? 'style' : 'config')">
      <button v-for="item in tabs" :id="'inspector-tab-' + item.key" :key="item.key" type="button" role="tab"
        :aria-controls="'inspector-' + item.key" :aria-selected="tab === item.key" :tabindex="tab === item.key ? 0 : -1"
        @click="tab = item.key">{{ item.label }}</button>
    </div>
    <!-- 切换时保留组件表单，避免丢失尚未应用的输入。 -->
    <div v-show="tab === 'config'" id="inspector-config" role="tabpanel" aria-labelledby="inspector-tab-config">
      <component v-if="editable" :is="editor" :definition="template" :initial="card" :guest="guest" :preview="preview"
        form-id="inspector-card-form" :disabled="disabled" :stale="false" @save="emit('details', $event)" />
      <p v-else class="form-error" role="alert">当前组件版本不能编辑这张卡片。</p>
    </div>
    <div v-show="tab === 'style'" id="inspector-style" role="tabpanel" aria-labelledby="inspector-tab-style">
      <CardStyleEditor :initial="card.appearance" :disabled="disabled || !editable" @change="emit('appearance', $event)" />
    </div>
    <div class="inspector-actions">
      <button v-if="editable && tab === 'config'" class="button primary compact" type="submit" form="inspector-card-form" :disabled="disabled">应用到草稿</button>
      <button v-if="editable && tab === 'style'" class="button subtle compact" type="reset" form="inspector-style-form" :disabled="disabled">恢复默认</button>
      <button class="button danger compact" type="button" :disabled="disabled" @click="emit('remove')">移出布局</button>
    </div>
  </div>
</template>
