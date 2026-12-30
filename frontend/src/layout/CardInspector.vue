<script setup lang="ts">
import { computed, type Component } from 'vue'
import type { CardDraft, CardTemplate, SavedCard } from '../app/api'
import StationIcon from '../app/StationIcon.vue'
import { typeIcon } from '../app/icons'

const props = defineProps<{
  guest?: boolean
  card: SavedCard
  template?: CardTemplate
  editor?: Component
  preview?: Component
  disabled: boolean
}>()
const emit = defineEmits<{ details: [draft: CardDraft]; remove: [] }>()
const editable = computed(() => props.editor && props.template && props.card.configVersion === props.template.configVersion)
</script>

<template>
  <div class="inspector-inner">
    <div class="inspector-title"><StationIcon :name="typeIcon(template?.icon)" />{{ template?.name ?? card.type }}</div>
    <component v-if="editable" :is="editor" :definition="template" :initial="card" :guest="guest" :preview="preview"
      form-id="inspector-card-form" :disabled="disabled" :stale="false" @save="emit('details', $event)" />
    <p v-else class="form-error" role="alert">当前组件版本不能编辑这张卡片。</p>
    <div class="inspector-actions">
      <button v-if="editable" class="button primary compact" type="submit" form="inspector-card-form" :disabled="disabled">应用到草稿</button>
      <button class="button danger compact" type="button" :disabled="disabled" @click="emit('remove')">移出布局</button>
    </div>
  </div>
</template>
