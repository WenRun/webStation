<script setup lang="ts">
import { computed } from 'vue'
import type { StationCardData } from '../app/api'
import { cardView } from '../cards/views'

const props = defineProps<{ card: StationCardData }>()
const view = computed(() => cardView(props.card.type))
</script>

<template>
  <article class="station-card">
    <component v-if="view" :is="view" :title="card.title" :variant="card.style" :config="card.config" />
  </article>
</template>

<style scoped>
.station-card { height: 100%; min-width: 0; overflow: hidden; }
</style>
