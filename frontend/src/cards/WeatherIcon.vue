<script setup lang="ts">
defineProps<{ kind: string }>()
</script>
<template>
  <svg class="wx-icon" viewBox="0 0 40 40" fill="none" aria-hidden="true">
    <g v-if="kind === 'sun' || kind === 'partly'" :transform="kind === 'partly' ? 'translate(14 -1) scale(.67)' : undefined"
      fill="#ffda48" stroke="#ffda48" stroke-width="2.6" stroke-linecap="round">
      <circle cx="20" cy="20" r="9" stroke="none"/>
      <path d="M20 3v4m0 26v4M3 20h4m26 0h4M8 8l3 3m18 18 3 3M8 32l3-3m18-18 3-3"/>
    </g>
    <g v-if="['partly','cloud','rain','snow','storm','fog'].includes(kind)"
      :transform="kind === 'partly' ? 'translate(0 6) scale(.88)' : ['rain','snow','storm','fog'].includes(kind) ? 'translate(2 -3) scale(.9)' : undefined">
      <path fill="#fff" d="M9 33a7 7 0 0 1-1-14 10.9 10.9 0 0 1 20.9-2.4A8.3 8.3 0 1 1 31 33Z"/>
    </g>
    <path v-if="kind === 'rain'" d="M12 30l-2 5m11-5-3 8m11-8-2 5" stroke="#73ddff" stroke-width="3" stroke-linecap="round"/>
    <path v-if="kind === 'storm'" d="M22 26l-7 8h6l-3 6 11-12h-7l3-5" fill="#ffda48"/>
    <path v-if="kind === 'snow'" d="M12 31v7m-4-4h8m10-3v7m-4-4h8" stroke="#b4efff" stroke-width="2.5" stroke-linecap="round"/>
    <path v-if="kind === 'fog'" d="M5 31h30M9 36h22" stroke="#d7eaff" stroke-width="2.5" stroke-linecap="round"/>
    <path v-if="kind === 'moon'" fill="#fff6cd" d="M16 4a16.8 16.8 0 1 0 20 21A16 16 0 0 1 16 4"/>
    <g v-if="['clock','calendar','air','sunset','alert','place'].includes(kind)" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">
      <g v-if="kind === 'clock'"><circle cx="20" cy="20" r="16"/><path d="M20 10v11l7 4"/></g>
      <g v-else-if="kind === 'calendar'"><rect x="4" y="7" width="32" height="29" rx="6"/><path d="M4 15h32M12 4v6m16-6v6M12 22h2m5 0h2m5 0h2M12 29h2m5 0h2"/></g>
      <path v-else-if="kind === 'air'" d="M4 14h14a5 5 0 1 0-5-5M3 21h28a5 5 0 1 0-5-5M7 28h15a4.5 4.5 0 1 1-4.5 4.5"/>
      <path v-else-if="kind === 'sunset'" d="M2 28h36M9 34h22M10 28a10 10 0 0 1 20 0M3 19l3 1m28 0 3-1M20 3v10m-4-4 4 4 4-4"/>
      <path v-else-if="kind === 'alert'" d="M17 6q3-5 6 0l15 25q2 4-3 4H5q-5 0-3-4Z M20 14v9m0 6v.2"/>
      <path v-else d="M3 20 37 3 22 37l-4-13Z" fill="currentColor" stroke="none"/>
    </g>
  </svg>
</template>
