<script setup lang="ts">
import { computed } from 'vue'
import type { StationCardData } from '../app/api'
import type { CardNavigation } from '../cards/linkNavigation'
import { appearanceInlineStyle } from '../cards/appearance'
import { cardView } from '../cards/views'

const props = defineProps<{ card: StationCardData; navigation?: CardNavigation }>()
const view = computed(() => cardView(props.card.type))
// 画布、预览与首页统一按当前工作区返回的卡片实例渲染。
const appearanceStyle = computed(() => appearanceInlineStyle(props.card.appearance))
</script>

<template>
  <!-- 卡片盒子（含样式类）由各类型的 View 渲染，首页和编辑画布共用同一个盒子；定制样式经透传落在卡片根元素上。 -->
  <component
    v-if="view" :is="view" :title="card.title" :variant="card.style" :config="card.config"
    :navigation="navigation" :card-id="navigation ? card.id : undefined" :style="appearanceStyle"
  />
</template>
