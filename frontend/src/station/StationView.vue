<script setup lang="ts">
import type { SessionViewer, StationCardData, StationLayout } from '../app/api'
import StationGrid from './StationGrid.vue'
import StationHeader from './StationHeader.vue'

defineProps<{ siteName: string; pending: boolean; viewer?: SessionViewer; signingOut?: boolean;
  layout?: StationLayout; cards?: readonly StationCardData[] }>()
defineEmits<{ logout: [] }>()
</script>

<template>
  <div class="station-shell">
    <div class="page-width station-page">
      <StationHeader :name="siteName" :viewer="viewer" :signing-out="signingOut" navigation @logout="$emit('logout')" />
      <main id="main-content" tabindex="-1" aria-label="导航" :aria-busy="pending">
        <StationGrid v-if="layout?.items.length && cards" :layout="layout" :cards="cards" label="导航卡片" />
        <slot />
      </main>
    </div>
  </div>
</template>

<style scoped>
.station-shell { container-type: inline-size; }
/* 用容器而非浏览器窗口计算页边距，让宽屏里的手机预览和手机首页一致。 */
.station-page { padding-inline: clamp(16px, 4cqi, 48px); }
.station-page :deep(.station-actions) { gap: clamp(8px, 3cqi, 18px); }
.station-page :deep(.account-entry) { max-width: clamp(52px, 21cqi, 140px); }
</style>
