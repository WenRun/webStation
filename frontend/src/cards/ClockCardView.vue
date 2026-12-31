<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { CardNavigation } from './linkNavigation'
import { DEFAULT_CITY_IDS, timeParts, worldCity } from './clockTime'
import { calendarVisual, cityVisual, nightPath, skyPeriod } from './clockVisual'
import { subscribeClock } from './clockTicker'
import ClockDial from './ClockDial.vue'
import ClockFlipUnit from './ClockFlipUnit.vue'
import ClockWorldMap from './ClockWorldMap.vue'
import ClockLandscape from './ClockLandscape.vue'
import ClockExtra from './ClockExtra.vue'
import './clock.css'
import '../styles/tile.css'

// 所有展示入口共用此卡片。设备时间只在浏览器读取，卡片名称用于无障碍标识。
const props = defineProps<{ title: string; variant: string; config?: Record<string, unknown>; navigation?: CardNavigation }>()
const now = ref(new Date())
let stop: (() => void) | undefined
onMounted(() => { stop = subscribeClock(t => { now.value = t }) })
onBeforeUnmount(() => stop?.())

const format = computed(() => props.config?.format === '12' ? '12' : '24')
const parts = computed(() => timeParts(now.value, format.value))
const hm = computed(() => `${parts.value.hh}:${parts.value.mm}`)
const hms = computed(() => `${hm.value}:${parts.value.ss}`)
const calendar = computed(() => calendarVisual(now.value))
const dateLabel = computed(() => `${now.value.getMonth() + 1}月${now.value.getDate()}日　星期${calendar.value.weekday}`)
const sky = computed(() => skyPeriod(now.value.getHours()))
const mapPath = computed(() => nightPath(now.value))
const cities = computed(() => {
  const raw = props.config?.cities
  const ids = Array.isArray(raw)
    ? [...new Set(raw.filter((id): id is string => typeof id === 'string' && !!worldCity(id)))].slice(0, 3) : []
  return (ids.length ? ids : DEFAULT_CITY_IDS).map(id => {
    const city = worldCity(id)!
    return { ...city, ...cityVisual(now.value, id, city.zone) }
  })
})
const extra = ['clear', 'rings', 'nixie', 'matrix']
const variant = computed(() => ['analog', 'digital', 'world', 'flip', 'calendar', 'aurora', ...extra].includes(props.variant) ? props.variant : 'digital')
</script>

<template>
  <article class="tile clock timepiece" :class="[`style-${variant}`, `${variant}-widget`]" :aria-label="`${title}时钟组件`">
    <span class="tile-background" aria-hidden="true"></span>
    <ClockExtra v-if="extra.includes(variant)" :variant="variant" :now="now" :date-label="dateLabel" />
    <div v-else-if="variant === 'analog'" class="clock-panel">
      <ClockDial :hour="now.getHours()" :minute="now.getMinutes()" :second="now.getSeconds()" :day="now.getDate()" :now="now" />
      <div class="analog-summary"><time>{{ now.getHours().toString().padStart(2, '0') }}:{{ parts.mm }}</time><div class="local-date">{{ dateLabel }}</div></div>
    </div>
    <div v-else-if="variant === 'digital'" class="clock-panel">
      <div class="glass-reading"><time>{{ hm }}</time><span class="seconds">{{ parts.meridiem }}{{ parts.ss }}</span></div>
      <div class="local-date">{{ dateLabel }}</div>
    </div>
    <div v-else-if="variant === 'world'" class="clock-panel">
      <ClockWorldMap :cities="cities" :night-path="mapPath" />
      <div class="cities">
        <div v-for="city in cities" :key="city.id" class="city" :class="{ night: city.night }">
          <ClockDial :hour="city.hour" :minute="city.minute" small />
          <div class="city-label">{{ city.name }}</div><time>{{ city.time }}</time><div class="city-offset">{{ city.offset }}</div>
        </div>
      </div>
    </div>
    <div v-else-if="variant === 'flip'" class="clock-panel">
      <div class="flip-body" role="img" :aria-label="parts.meridiem + hm">
        <ClockFlipUnit :value="parts.hh" :minute="now.getTime()" /><span></span><ClockFlipUnit :value="parts.mm" :minute="now.getTime()" />
      </div>
      <div class="local-date">{{ parts.meridiem }}{{ dateLabel }}</div>
    </div>
    <div v-else-if="variant === 'calendar'" class="clock-panel">
      <div class="tearoff"><strong>{{ now.getMonth() + 1 }}月 · 星期{{ calendar.weekday }}</strong>
        <b>{{ now.getDate() }}</b><time>{{ parts.meridiem }}{{ hms }}</time></div>
      <div class="dates">
        <div class="weekdays"><span v-for="(day, i) in '一二三四五六日'" :key="i">{{ day }}</span></div>
        <div class="week-strip"><span v-for="(day, i) in calendar.week" :key="i" :aria-current="day.current ? 'date' : undefined">{{ day.day }}</span></div>
        <div class="month-grid"><span v-for="(day, i) in calendar.month" :key="i" :aria-current="day.current ? 'date' : undefined">{{ day.day }}</span></div>
      </div>
    </div>
    <div v-else class="clock-panel" :data-sky="sky">
      <ClockLandscape /><time>{{ hm }}</time><div class="local-date">{{ parts.meridiem }}{{ dateLabel }}</div>
    </div>
  </article>
</template>
