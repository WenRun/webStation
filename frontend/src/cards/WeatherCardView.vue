<script setup lang="ts">
import { computed, inject, onBeforeUnmount, watch, ref } from 'vue'
import { previewWeather, type WeatherData } from '../app/api'
import type { CardNavigation } from './linkNavigation'
import { requestWeather, weatherPreviewKey } from './weatherRuntime'
import { dayLabel, hourLabel, temperature, weatherCondition } from './weatherVisual'
import WeatherIcon from './WeatherIcon.vue'
import './weather.css'
import '../styles/tile.css'

const props = defineProps<{ title: string; variant: string; config?: Record<string, unknown>; cardId?: string; navigation?: CardNavigation; sample?: WeatherData }>()
const data = ref<WeatherData | null>(props.sample ?? null)
const preview = inject(weatherPreviewKey, false)
let generation = 0
let timer: ReturnType<typeof setInterval> | undefined
let delay: ReturnType<typeof setTimeout> | undefined
let request: AbortController | undefined
watch(() => preview ? [props.config?.city, props.config?.unit, props.config?.latitude, props.config?.longitude, props.variant] : [],
  ([city, unit, latitude, longitude, style]) => {
    if (!preview || props.sample) return
    generation++
    const current = generation
    request?.abort()
    clearTimeout(delay)
    clearInterval(timer)
    data.value = null
    if (typeof city !== 'string' || !city.trim()) return
    const params = new URLSearchParams({ city, unit: unit === 'F' ? 'F' : 'C', style: String(style) })
    if (typeof latitude === 'number' && typeof longitude === 'number') {
      params.set('latitude', String(latitude))
      params.set('longitude', String(longitude))
    }
    const refresh = () => {
      request?.abort()
      request = new AbortController()
      void previewWeather(params, request.signal).then(result => {
        if (current === generation) data.value = result
      }).catch(() => { /* 预览失败时保留无数据状态。 */ })
    }
    delay = setTimeout(() => {
      refresh()
      timer = setInterval(refresh, style === 'alert' ? 5 * 60000 : 15 * 60000)
    }, 350)
  }, { immediate: true })
watch(() => [props.cardId, props.navigation?.personal, props.variant] as const, ([id, personal, style]) => {
  if (preview || props.sample) return
  generation++
  data.value = null
  if (timer) clearInterval(timer)
  if (!id || personal === undefined) return
  const current = generation
  const refresh = () => requestWeather(id, personal, result => { if (current === generation) data.value = result })
  refresh()
  timer = setInterval(refresh, (style === 'alert' ? 5 : 15) * 60 * 1000)
}, { immediate: true })
onBeforeUnmount(() => { generation++; request?.abort(); clearTimeout(delay); clearInterval(timer) })
const variant = computed(() => ['current','wide','hourly','weekly','air','sunset','alert','weeklist'].includes(props.variant) ? props.variant : 'current')
const city = computed(() => typeof props.config?.city === 'string' ? props.config.city : '')
const temp = (v: number) => temperature(v, props.config?.unit)
const condition = computed(() => weatherCondition(data.value?.code ?? 0, data.value?.day))
const today = computed(() => data.value?.days[0])
const range = computed(() => {
  const days = data.value?.days ?? []
  const low = Math.min(...days.map(d => d.min))
  const high = Math.max(...days.map(d => d.max))
  const span = high - low || 1
  return days.map(d => ({ ...d, style: { '--start': (100 * (d.min - low) / span) + '%', '--end': (100 * (high - d.max) / span) + '%' } }))
})
const airLabel = computed(() => {
  const a = data.value?.air?.aqi
  if (data.value?.air?.category) return data.value.air.category
  return a == null ? '' : a <= 50 ? '优' : a <= 100 ? '良' : a <= 150 ? '对敏感人群不健康' : a <= 200 ? '不健康' : a <= 300 ? '非常不健康' : '危险'
})
const heading: Record<string, string> = { hourly: '逐小时预报', weekly: '七日天气', air: '空气质量', sunset: '日出日落', alert: '天气预警', weeklist: '一周天气' }
const headingIcon: Record<string, string> = { hourly: 'clock', weekly: 'calendar', air: 'air', sunset: 'sunset', alert: 'alert', weeklist: 'calendar' }
</script>
<template>
  <article class="tile weather-widget" :class="'wx-' + variant" :aria-label="title + '天气组件'">
    <span class="tile-background" aria-hidden="true"></span>
    <div class="wx" :class="'wx-' + variant">
      <template v-if="variant === 'current' || variant === 'wide'">
        <div class="wx-now">
          <div><div class="wx-city">{{ city || '未选择城市' }}<WeatherIcon kind="place" /></div>
            <div v-if="data" class="wx-temp">{{ temp(data.temperature) }}</div></div>
          <div v-if="data" class="wx-sky"><WeatherIcon :kind="condition.icon" />{{ condition.label }}
            <div v-if="today" class="wx-extremes">最高 {{ temp(today.max) }}　最低 {{ temp(today.min) }}</div></div>
        </div>
        <div v-if="data" class="wx-details"><span>体感 {{ temp(data.feels) }}</span><span>湿度 {{ data.humidity }}%</span><span>风速 {{ data.wind }} m/s</span></div>
      </template>
      <div v-else class="wx-title"><WeatherIcon :kind="headingIcon[variant] ?? 'calendar'" />{{ heading[variant] }} · {{ city }}</div>
      <div v-if="!data" class="wx-empty">暂无天气数据</div>
      <template v-else>
        <div v-if="variant === 'current' || variant === 'wide' || variant === 'hourly'" class="wx-hours">
          <div v-for="(hour, i) in data.hours" :key="hour.time"><span>{{ i ? hourLabel(hour.time) : '现在' }}</span>
            <WeatherIcon :kind="weatherCondition(hour.code).icon" /><b>{{ temp(hour.temperature) }}</b></div>
        </div>
        <div v-if="variant === 'hourly'" class="wx-caption">降水概率 {{ data.hours[0]?.precipitation ?? '—' }}%</div>
        <div v-if="variant === 'weekly' || variant === 'weeklist'" class="wx-days">
          <div v-for="(day, i) in range" :key="day.date" class="wx-day">
            <span>{{ dayLabel(day.date, i) }}</span><WeatherIcon :kind="weatherCondition(day.code).icon" />
            <span class="wx-low">{{ temp(day.min) }}</span><span class="wx-range" :style="day.style"></span><span>{{ temp(day.max) }}</span>
          </div>
        </div>
        <div v-if="variant === 'current'" class="wx-days">
          <div v-for="(day, i) in range.slice(0, 5)" :key="day.date" class="wx-day">
            <span>{{ dayLabel(day.date, i) }}</span><WeatherIcon :kind="weatherCondition(day.code).icon" />
            <span class="wx-low">{{ temp(day.min) }}</span><span class="wx-range" :style="day.style"></span><span>{{ temp(day.max) }}</span>
          </div>
        </div>
        <template v-if="variant === 'air'">
          <template v-if="data.air"><div class="wx-value">{{ Math.round(data.air.aqi) }} <span>{{ airLabel }}</span></div>
            <div class="wx-scale" :style="{ '--aqi-position': Math.min(100, Math.max(0, data.air.aqi / 300 * 100)) + '%' }"></div>
            <div class="wx-caption">{{ data.air.standard || '美国 AQI' }}<template v-if="data.air.pm25 != null"> · PM2.5 {{ data.air.pm25 }} μg/m³</template></div></template>
          <div v-else class="wx-empty">暂无空气质量数据</div>
        </template>
        <template v-if="variant === 'sunset' && today">
          <div class="wx-value">{{ hourLabel(today.sunset) }}</div>
          <div class="wx-path" aria-hidden="true"><svg viewBox="0 0 300 80" preserveAspectRatio="none">
            <path d="M0 73Q26 73 52 51M248 51Q274 73 300 73" fill="none" stroke="#fff6" stroke-width="3"/>
            <path d="M52 51C76 32 103 8 150 8S224 32 248 51" fill="none" stroke="#ffebbb" stroke-width="3"/>
          </svg></div>
          <div class="wx-info">日出 {{ hourLabel(today.sunrise) }}</div>
          <div class="wx-caption">白昼 {{ Math.floor(today.daylight / 3600) }} 小时 {{ Math.floor(today.daylight % 3600 / 60) }} 分钟</div>
        </template>
        <template v-if="variant === 'alert'">
          <div v-if="data.alerts === null" class="wx-info">该地区官方预警数据暂不可用</div>
          <div v-else-if="!data.alerts.length" class="wx-info">当前无有效官方预警</div>
          <div v-else class="wx-warning"><WeatherIcon kind="alert" /><strong>{{ data.alerts[0]?.title }}</strong>
            <div class="wx-info">{{ data.alerts[0]?.description }}</div></div>
          <small v-if="data.source === 'qweather'" class="wx-caption">预警可能延迟或过时，以官方发布为准。</small>
        </template>
      </template>
    </div>
    <details v-if="data?.source === 'qweather'" class="wx-source-details">
      <summary>数据来源</summary>
      <div><a href="https://developer.qweather.com/attribution.html" target="_blank" rel="noopener noreferrer">和风天气归因</a>
        <p v-for="item in data.attributions?.filter(a => !a.startsWith('https://'))" :key="item">{{ item }}</p></div>
    </details>
    <a v-if="!sample && data && data.source !== 'qweather' && variant === 'alert' && data.alerts !== null" class="wx-attribution wx-nws"
      href="https://www.weather.gov/" target="_blank" rel="noopener noreferrer">NWS</a>
    <a v-if="!sample && data" class="wx-attribution" :href="data.source === 'qweather' ? 'https://www.qweather.com/' : 'https://open-meteo.com/'" target="_blank" rel="noopener noreferrer"
       :aria-label="data.source === 'qweather' ? '天气数据来源 和风天气' : '天气数据来源 Open-Meteo'">{{ data.source === 'qweather' ? '和风天气' : 'Open-Meteo' }}</a>
  </article>
</template>
