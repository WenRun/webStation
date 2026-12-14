<script setup lang="ts">
import { computed } from 'vue'
import type { StationCardData } from '../app/api'
import type { CardNavigation } from '../cards/linkNavigation'
import { cardView } from '../cards/views'

const props = defineProps<{ card: StationCardData; navigation?: CardNavigation }>()
const view = computed(() => cardView(props.card.type))
</script>

<template>
  <!-- 卡片盒子（含样式类）由各类型的 View 渲染，首页和编辑画布共用同一个盒子。 -->
  <component v-if="view" :is="view" :title="card.title" :variant="card.style" :config="card.config" :navigation="navigation" />
</template>
