<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { safeAssetUrl } from '../station/assetUrls'
import StationIcon from './StationIcon.vue'

const props = defineProps<{ name: string; logoUrl?: string | null; hideLogo?: boolean; hideName?: boolean }>()
const currentLogo = computed(() => safeAssetUrl(props.logoUrl))
const failedLogo = ref('')
watch(currentLogo, () => { failedLogo.value = '' })
// Logo 加载失败时回退为内置的网格标记，不留空位。
const hasLogo = computed(() => !!currentLogo.value && failedLogo.value !== currentLogo.value)
</script>

<template>
  <!-- 首页顶栏、公开页头和后台侧栏共用的站点品牌；名称与 Logo 可按导航显隐设置分别隐藏。 -->
  <RouterLink v-if="!hideLogo || !hideName" class="brand" to="/" :aria-label="name">
    <span v-if="!hideLogo" class="brand-mark" :class="{ uploaded: hasLogo }">
      <img v-if="hasLogo" :key="currentLogo" :src="currentLogo" alt="" @error="failedLogo = currentLogo ?? ''" />
      <StationIcon v-else name="grid" />
    </span>
    <span v-if="!hideName" class="brand-name">{{ name }}</span>
  </RouterLink>
</template>
