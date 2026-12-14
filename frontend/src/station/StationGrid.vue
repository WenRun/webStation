<script setup lang="ts">
import { computed, ref } from 'vue'
import type { GridRect, StationCardData, StationLayout } from '../app/api'
import type { CardNavigation } from '../cards/linkNavigation'
import { gridStyle, readingOrder, spansPhone } from './grid'
import StationCard from './StationCard.vue'

const props = defineProps<{
  layout: StationLayout; cards: readonly StationCardData[]; canvas?: boolean; rows?: number; selectedId?: string; heldId?: string;
  label: string; navigation?: CardNavigation; candidate?: { rect: GridRect; valid: boolean }
}>()
const element = ref<HTMLElement>()
defineExpose({ element })

const entries = computed(() => {
  const cardsById = new Map(props.cards.map(card => [card.id, card]))
  return [...props.layout.items].sort(readingOrder).flatMap(item => {
    const card = cardsById.get(item.cardId)
    return card ? [{ item, card }] : []
  })
})
</script>

<template>
  <!-- 首页按容器宽度重排；编辑画布（edit-grid）始终保持保存的坐标，重排规则见 styles/home.css。 -->
  <div ref="element" class="station-grid" :class="canvas ? 'edit-grid' : 'home-grid'" role="group" :aria-label="label"
    :style="canvas ? { '--canvas-rows': rows ?? 10 } : undefined">
    <div v-for="{ item, card } in entries" :key="item.cardId" class="station-tile" :data-card-id="item.cardId"
      :data-phone-full="canvas || spansPhone(item.w, item.h) ? '' : undefined" :style="gridStyle(item)">
      <!-- edit-tile 没有专属样式，只作为画布卡片的标识；选中描边和拖动变淡见 styles/workspace.css 的 .edit-grid 规则。 -->
      <StationCard :card="card" :navigation="canvas ? undefined : navigation"
        :class="{ 'edit-tile': canvas, selected: item.cardId === selectedId, held: item.cardId === heldId }" />
      <slot v-if="canvas" name="controls" :item="item" :card="card" />
    </div>
    <div v-if="canvas && candidate" class="station-ghost" :class="{ invalid: !candidate.valid }" :style="gridStyle(candidate.rect)" aria-hidden="true" />
  </div>
</template>
