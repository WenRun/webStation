<script setup lang="ts">
import { computed, ref, watch } from 'vue'

const props = defineProps<{ username: string; src?: string | null }>()
const failed = ref(false)
const safeSrc = computed(() => typeof props.src === 'string' && /^\/api\/assets\/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(props.src)
  ? props.src : undefined)
watch(() => [props.username, safeSrc.value], () => { failed.value = false }, { flush: 'sync' })

function unavailable(event: Event) {
  // 忽略换头像或换号前的延迟错误，只对当前同源图片启用首字母兜底。
  if ((event.currentTarget as HTMLImageElement).getAttribute('src') === safeSrc.value) failed.value = true
}
</script>

<template>
  <span class="station-avatar" aria-hidden="true">
    <img v-if="safeSrc && !failed" :key="safeSrc" :src="safeSrc" alt="" @error="unavailable" />
    <span v-else>{{ username.charAt(0).toUpperCase() }}</span>
  </span>
</template>

<style scoped>
.station-avatar { display: inline-flex; width: 100%; aspect-ratio: 1; overflow: hidden; border-radius: 50%;
  align-items: center; justify-content: center; color: #3734a6; background: #eef0fe; font-weight: 700; }
.station-avatar img { width: 100%; height: 100%; object-fit: cover; }
</style>
