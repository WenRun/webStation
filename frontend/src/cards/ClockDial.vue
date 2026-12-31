<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
const props = defineProps<{ hour: number; minute: number; second?: number; day?: number; small?: boolean; now?: Date }>()
const sweep = ref<SVGGElement>()
const ticks = Array.from({ length: 60 }, (_, i) => ({ angle: i * 6, major: i % 5 === 0 }))
const numbers = Array.from({ length: 12 }, (_, i) => ({
  value: i || 12, x: (69 * Math.sin(i * Math.PI / 6)).toFixed(1),
  y: (1 - 69 * Math.cos(i * Math.PI / 6)).toFixed(1), index: i,
}))
const hourAngle = computed(() => props.hour % 12 * 30 + props.minute / 2)
const minuteAngle = computed(() => props.minute * 6 + (props.second ?? 0) / 10)
let motion: Animation | undefined
let reduced: MediaQueryList | undefined
function syncSweep() {
  const hand = sweep.value, date = props.now
  if (!hand || !date) return
  if (reduced?.matches || !hand.animate) {
    motion?.cancel()
    motion = undefined
    hand.style.transform = `rotate(${date.getSeconds() * 6}deg)`
    return
  }
  motion ??= hand.animate([{ transform: 'rotate(0deg)' }, { transform: 'rotate(360deg)' }], { duration: 60000, iterations: Infinity })
  const ms = date.getSeconds() * 1000 + date.getMilliseconds()
  const drift = Math.abs(Number(motion.currentTime ?? 0) % 60000 - ms)
  if (Math.min(drift, 60000 - drift) > 80) motion.currentTime = ms
}
onMounted(() => {
  reduced = window.matchMedia('(prefers-reduced-motion: reduce)')
  reduced.addEventListener('change', syncSweep)
  syncSweep()
})
watch(() => props.now, syncSweep, { flush: 'post' })
onBeforeUnmount(() => { motion?.cancel(); reduced?.removeEventListener('change', syncSweep) })
</script>

<template>
  <div class="bezel" aria-hidden="true">
    <svg viewBox="-100 -100 200 200" class="dial">
      <g stroke="currentColor">
        <path v-for="tick in ticks" :key="tick.angle" :transform="`rotate(${tick.angle})`"
          :d="`M0 -94v${tick.major ? 10 : 4}`" :stroke-width="tick.major ? 2.8 : 1.1" :opacity="tick.major ? 1 : .58" />
      </g>
      <g text-anchor="middle" dominant-baseline="central" fill="currentColor">
        <template v-for="number in numbers" :key="number.index">
          <template v-if="!small && number.index === 3">
            <rect x="55" y="-10" width="29" height="20" rx="4" fill="currentColor" opacity=".09" />
            <text class="dial-date" x="69.5" y="1">{{ day }}</text>
          </template>
          <text v-else-if="!small || number.index % 3 === 0" :x="number.x" :y="number.y">{{ number.value }}</text>
        </template>
      </g>
      <g stroke="currentColor" stroke-linecap="round" class="dial-hands">
        <path :transform="`rotate(${hourAngle})`" d="M0 7V-48" :stroke-width="small ? 10 : 7" />
        <path :transform="`rotate(${minuteAngle})`" d="M0 9V-77" :stroke-width="small ? 6 : 4.5" />
      </g>
      <circle r="6" fill="currentColor" />
      <g v-if="!small" ref="sweep" class="sweep">
        <path d="M0 23V-91" stroke="#fa5624" stroke-width="1.65" />
        <circle cy="21" r="3.6" fill="#fa5624" />
      </g>
      <circle r="3.6" fill="#fa5624" /><circle r="1.6" fill="#fff8e8" />
    </svg>
  </div>
</template>
