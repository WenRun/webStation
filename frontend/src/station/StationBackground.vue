<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import type { StationBackground } from '../app/api'
import { safeAssetUrl } from './assetUrls'
import { initialBackgroundIndex, nextBackgroundIndex } from './background'

const props = defineProps<{ background: StationBackground }>()
const index = ref(-1)
const broken = ref('')
let timer: ReturnType<typeof setTimeout> | undefined
const image = computed(() => props.background.images[index.value])
const desktop = computed(() => safeAssetUrl(image.value?.url))
const mobile = computed(() => safeAssetUrl(image.value?.mobileUrl))

function schedule() {
  clearTimeout(timer)
  if (document.hidden || props.background.mode !== 'rotation' || props.background.images.length < 2) return
  timer = setTimeout(() => {
    index.value = nextBackgroundIndex(index.value, props.background.images.length)
    broken.value = ''
    schedule()
  }, props.background.intervalSeconds * 1000)
}

watch(() => props.background, background => {
  // 只渲染当前一张，source 由浏览器择一请求，不预加载其他图库图片。
  index.value = initialBackgroundIndex(background)
  broken.value = ''
  schedule()
}, { immediate: true })
onMounted(() => document.addEventListener('visibilitychange', schedule))
onUnmounted(() => { clearTimeout(timer); document.removeEventListener('visibilitychange', schedule) })
</script>

<template>
  <picture v-if="desktop && broken !== desktop" :key="desktop" class="station-background" aria-hidden="true">
    <source v-if="mobile" media="(max-width: 680px)" :srcset="mobile" />
    <img :src="desktop" alt="" fetchpriority="low" decoding="async" @error="broken = desktop" />
  </picture>
</template>

<style scoped>
.station-background { position: absolute; inset: 0; z-index: -1; pointer-events: none; overflow: hidden; }
.station-background img { position: sticky; top: 0; display: block; width: 100%; height: 100vh; height: 100svh; object-fit: cover; }
.station-background::after { content: ''; position: absolute; inset: 0; background: rgb(243 245 249 / 44%); }
</style>
