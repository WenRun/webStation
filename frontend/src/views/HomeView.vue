<script setup lang="ts">
import { computed, onUnmounted, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import { loadHome, loadPing } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationView from '../station/StationView.vue'
import type { Latency } from '../station/network'

// 探针超过这个时间没有返回就按测不到处理，避免角标一直停在旧数值。
const PROBE_TIMEOUT = 5000
const route = useRoute()
const publicOnly = computed(() => route.query.view === 'public')
const { value: home, error, pending, refresh } = useSessionRead(signal => loadHome(signal, publicOnly.value))
watch(publicOnly, refresh, { flush: 'sync' })
const { signingOut, signOutFailed, signOut } = useSignOut(() => announceSessionChange())
const latency = shallowRef<Latency>()
let probe: AbortController | undefined
let probeTimer: ReturnType<typeof setTimeout> | undefined
watch(home, (current) => {
  document.title = current?.appearance.name ?? 'webStation'
  // 首屏只等 /api/home；测速在导航数据到达后才发出，不参与渲染，也不阻塞页面。
  if (current) void measureLatency()
})

/** 测一次到站点的往返时间。只保留最近一次：再次点击或数据刷新时，还在路上的那一次会被放弃。 */
async function measureLatency() {
  clearTimeout(probeTimer)
  probe?.abort()
  const request = new AbortController()
  probe = request
  probeTimer = setTimeout(() => request.abort(), PROBE_TIMEOUT)
  const started = performance.now()
  try {
    await loadPing(request.signal)
    if (probe === request) latency.value = Math.max(1, Math.round(performance.now() - started))
  } catch {
    // 超时和网络错误都记为测不到；被更新的测量取代的那一次不写入。
    if (probe === request) latency.value = 'failed'
  } finally {
    clearTimeout(probeTimer)
  }
}

onUnmounted(() => {
  clearTimeout(probeTimer)
  const current = probe
  probe = undefined
  current?.abort()
})
</script>

<template>
  <StationView :site-name="home?.appearance.name ?? 'webStation'" :pending="pending" :appearance="home?.appearance"
    :viewer="home?.viewer" :layout="home?.layout" :cards="home?.cards" :signing-out="signingOut" :latency="latency"
    :can-publish="home?.view === 'personal' && home.canPublish"
    :client-network="home?.view === 'personal' ? home.network.clientNetwork : undefined" navigation-enabled
    @remeasure="measureLatency" @logout="signOut">
    <p v-if="pending" class="sr-only" role="status">正在加载导航</p>
    <section v-else-if="error" class="home-notice" aria-labelledby="load-error">
      <p id="load-error" role="alert">暂时无法加载导航，请稍后重试。</p>
      <button class="button" type="button" @click="refresh">重试</button>
    </section>
    <p v-if="signOutFailed && home?.viewer" class="home-notice form-error" role="alert">暂时无法确认退出，请重试。</p>
  </StationView>
</template>
