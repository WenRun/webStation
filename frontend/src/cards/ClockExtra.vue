<script setup lang="ts">
import { computed } from 'vue'
import { filaments, glyphs } from './clockGlyphs'

const props = defineProps<{ variant: string; now: Date; dateLabel: string }>()
const pad = (n: number) => String(n).padStart(2, '0')
const hour = computed(() => props.now.getHours())
const minute = computed(() => props.now.getMinutes())
const second = computed(() => props.now.getSeconds())
const hm = computed(() => pad(hour.value) + ':' + pad(minute.value))
const digits = computed(() => pad(hour.value) + pad(minute.value))
const allDigits = computed(() => digits.value + pad(second.value))
const angles = computed(() => {
  // 时环十二小时一圈，分环包含秒的偏移，三环与指针使用相同角度。
  const minutes = minute.value + second.value / 60
  return [((hour.value % 12) + minutes / 60) * 30, minutes * 6, second.value * 6]
})
const weekday = computed(() => (props.now.getDay() + 6) % 7)
const ledRow = Array.from({ length: 39 }, (_, x) => `M${x} 0h.001`).join('')
const ledPositions = [0, 6, 14, 20, 28, 34]
</script>

<template>
  <div v-if="variant === 'clear'" class="clock-panel">
    <time>{{ hm }}</time><div class="local-date">{{ dateLabel }}</div>
  </div>
  <div v-else-if="variant === 'rings'" class="clock-panel">
    <div class="orbit">
      <div v-for="(angle, i) in angles" :key="i" class="orbit-track" :style="{ '--angle': angle + 'deg' }"><i></i></div>
      <svg class="orbit-hands" viewBox="-100 -100 200 200" aria-hidden="true">
        <circle r="90" pathLength="12" stroke-dasharray=".01 .99" stroke-width="7" opacity=".6" />
        <path :transform="`rotate(${angles[0]})`" d="M0 8V-48" stroke-width="10" />
        <path :transform="`rotate(${angles[1]})`" d="M0 8V-72" stroke-width="6" />
        <circle r="6" fill="#ffac8e" stroke="none" />
      </svg>
    </div>
    <div class="orbit-meta">
      <div class="orbit-reading"><time>{{ hm }}</time><small>{{ pad(second) }}</small></div>
      <div class="local-date">{{ dateLabel }}</div>
    </div>
  </div>
  <div v-else-if="variant === 'nixie'" class="clock-panel">
    <div class="tubes" role="img" :aria-label="hm">
      <template v-for="(digit, i) in digits" :key="i">
        <span v-if="i === 2" class="tube-separator"></span>
        <div class="tube">
          <svg viewBox="0 0 60 90" aria-hidden="true">
            <path class="cathodes" :d="filaments.join(' ')" />
            <path class="filament" :d="filaments[Number(digit)]" />
          </svg>
          <div class="mesh"></div>
        </div>
      </template>
    </div>
    <div class="local-date">{{ dateLabel }}</div>
  </div>
  <div v-else class="clock-panel">
    <svg class="led-board" viewBox="-0.5 -0.5 39 7" role="img" :aria-label="hm + ':' + pad(second)">
      <path v-for="y in 7" :key="y" class="pixels-off" :transform="`translate(0 ${y - 1})`" :d="ledRow" />
      <path class="pixels-on" d="M12 2h.001M12 4h.001M26 2h.001M26 4h.001" />
      <path v-for="(x, i) in ledPositions" :key="x" class="pixels-on led-digit"
        :transform="`translate(${x} 0)`" :d="glyphs[Number(allDigits[i])]" />
    </svg>
    <div class="led-week">
      <span v-for="(day, i) in ['MON','TUE','WED','THU','FRI','SAT','SUN']" :key="day"
        :aria-current="i === weekday ? 'date' : undefined">{{ day }}</span>
    </div>
  </div>
</template>
