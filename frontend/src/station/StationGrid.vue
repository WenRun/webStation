<script setup lang="ts">
import { computed, ref } from 'vue'
import type { GridRect, StationCardData, StationLayout } from '../app/api'
import type { CardNavigation } from '../cards/linkNavigation'
import { gridStyle, readingOrder } from './grid'
import StationCard from './StationCard.vue'

const props = defineProps<{
  layout: StationLayout; cards: readonly StationCardData[]; canvas?: boolean; rows?: number;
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
  <div class="station-grid-frame" :class="{ 'station-canvas': canvas }">
    <div ref="element" class="station-grid" role="group" :aria-label="label"
      :style="canvas ? { '--canvas-rows': rows ?? 10 } : undefined">
      <div v-for="{ item, card } in entries" :key="item.cardId" class="station-tile" :data-card-id="item.cardId" :style="gridStyle(item)">
        <StationCard :card="card" :navigation="canvas ? undefined : navigation" />
        <slot v-if="canvas" name="controls" :item="item" :card="card" />
      </div>
      <div v-if="canvas && candidate" class="station-ghost" :class="{ invalid: !candidate.valid }" :style="gridStyle(candidate.rect)" aria-hidden="true" />
    </div>
  </div>
</template>

<style scoped>
.station-grid-frame { container: station-layout / inline-size; min-width: 0; }
.station-grid {
  --station-gap: 8px;
  --station-row: 60px;
  display: grid;
  grid-template-columns: repeat(24, minmax(0, 1fr));
  grid-auto-rows: var(--station-row);
  gap: var(--station-gap);
}
.station-tile, .station-ghost {
  grid-column: var(--grid-x) / span var(--grid-w);
  grid-row: var(--grid-y) / span var(--grid-h);
  min-width: 0;
  position: relative;
}
.station-canvas .station-grid {
  grid-template-rows: repeat(var(--canvas-rows), var(--station-row));
  background-image: linear-gradient(to right, #dbe3ef 1px, transparent 1px), linear-gradient(to bottom, #dbe3ef 1px, transparent 1px);
  background-size: calc((100% + var(--station-gap)) / 24) 100%, 100% calc(var(--station-row) + var(--station-gap));
}
.station-ghost { pointer-events: none; z-index: 3; border: 2px dashed #19694d; border-radius: 9px; background: #b5edce88; }
.station-ghost.invalid { border-color: #a63239; background: #f8c8c988; }
/* 只按导航画布的可用宽度重排；同宽预览和首页使用完全相同的断点。编辑画布始终保持坐标。 */
@container station-layout (max-width: 1023px) {
  .station-grid-frame:not(.station-canvas) .station-grid { grid-template-columns: repeat(12, minmax(0, 1fr)); }
  .station-grid-frame:not(.station-canvas) .station-tile {
    grid-column: auto / span var(--tablet-w);
    grid-row: auto / span var(--grid-h);
  }
}
@container station-layout (max-width: 680px) {
  .station-grid-frame:not(.station-canvas) .station-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .station-grid-frame:not(.station-canvas) .station-tile { grid-column: auto / span var(--phone-w); }
}
@container station-layout (max-width: 360px) {
  .station-grid-frame:not(.station-canvas) .station-grid { grid-template-columns: minmax(0, 1fr); }
  .station-grid-frame:not(.station-canvas) .station-tile { grid-column: auto; }
}
</style>
