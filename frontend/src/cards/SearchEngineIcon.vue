<script setup lang="ts">
import { ref, watchEffect } from 'vue'
import { ICON_SIZE, type SearchEngine } from './searchNavigate'
import './search.css'

const props = defineProps<{ engine: SearchEngine }>()
const canvas = ref<HTMLCanvasElement>()
watchEffect(() => {
  const icon = props.engine.icon
  if (!canvas.value || !icon.startsWith('rgba:')) return
  const pixels = Uint8ClampedArray.from(atob(icon.slice(5)), c => c.charCodeAt(0))
  canvas.value.getContext('2d')?.putImageData(new ImageData(pixels, ICON_SIZE, ICON_SIZE), 0, 0)
})
</script>

<template>
  <span class="search-engine-icon" aria-hidden="true">
    <canvas v-if="engine.icon.startsWith('rgba:')" ref="canvas" :width="ICON_SIZE" :height="ICON_SIZE" />
    <svg v-else-if="engine.icon === 'google'" viewBox="0 0 48 48" role="img" aria-hidden="true">
      <path fill="#4285F4" d="M43.6 24.5c0-1.4-.1-2.8-.4-4.1H24v7.8h11c-.5 2.5-1.9 4.6-4.1 6v5.1h6.6c3.9-3.6 6.1-8.8 6.1-14.8Z" />
      <path fill="#34A853" d="M24 44c5.5 0 10.1-1.8 13.5-4.8l-6.6-5.1c-1.8 1.2-4.1 2-6.9 2-5.3 0-9.8-3.6-11.4-8.4H5.8v5.3C9.2 39.6 16 44 24 44Z" />
      <path fill="#FBBC05" d="M12.6 27.7c-.4-1.2-.7-2.4-.7-3.7s.2-2.5.7-3.7V15H5.8C4.4 17.7 3.6 20.8 3.6 24s.8 6.3 2.2 9l6.8-5.3Z" />
      <path fill="#EA4335" d="M24 11.2c3 0 5.7 1 7.8 3.1l5.8-5.8C34.1 5.2 29.5 3.4 24 3.4c-8 0-14.8 4.4-18.2 11.6l6.8 5.3c1.6-4.8 6.1-9.1 11.4-9.1Z" />
    </svg>
    <span v-else class="search-engine-badge" :class="{ 'engine-baidu': engine.icon === 'baidu' }">{{
      engine.icon === 'baidu' ? '百' : [...engine.name.trim()][0] || '?'
    }}</span>
  </span>
</template>
