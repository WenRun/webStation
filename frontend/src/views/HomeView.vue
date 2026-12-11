<script setup lang="ts">
import { onMounted, onUnmounted, ref, shallowRef } from 'vue'
import { loadHome, type PublicHome } from '../app/api'
import StationView from '../station/StationView.vue'

const home = shallowRef<PublicHome>()
const pending = ref(true)
const failed = ref(false)
let activeRequest: AbortController | undefined

async function refresh() {
  // 重试或离开页面时取消旧请求，防止迟到的响应覆盖新状态。
  activeRequest?.abort()
  const request = new AbortController()
  activeRequest = request
  pending.value = true
  failed.value = false
  try {
    const current = await loadHome(request.signal)
    if (!request.signal.aborted) {
      home.value = current
      document.title = current.appearance.name
    }
  } catch {
    if (!request.signal.aborted) failed.value = true
  } finally {
    if (!request.signal.aborted) pending.value = false
  }
}

onMounted(refresh)
onUnmounted(() => activeRequest?.abort())
</script>

<template>
  <StationView :site-name="home?.appearance.name ?? 'webStation'" :pending="pending">
    <p v-if="pending" class="sr-only" role="status">正在加载导航</p>
    <section v-else-if="failed" class="status-panel" aria-labelledby="load-error">
      <p id="load-error" role="alert">暂时无法加载导航，请稍后重试。</p>
      <button type="button" @click="refresh">重试</button>
    </section>
  </StationView>
</template>
