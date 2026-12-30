<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { CardNavigation } from './linkNavigation'
import {
  DEFAULT_CITY_IDS, auroraDate, flipDate, greeting, longDate, longWeekday, monthName, shortDate,
  timeParts, worldCity, zoneDay, zoneTime,
} from './clockTime'
import { subscribeClock } from './clockTicker'
import './clock.css'
import '../styles/tile.css'

// 首页、访客页和编辑画布共用的时钟卡片；时间按访问设备时区在浏览器端计算。
// title 是卡片名称，只进 aria 标识，管理界面（编辑弹窗、数据管理列表）另行直接取名称。
// navigation 由链接卡使用，时钟卡声明仅为避免它被透传成 DOM 属性。
const props = defineProps<{ title: string; variant: string; config?: Record<string, unknown>; navigation?: CardNavigation }>()

const now = ref(new Date())
const root = ref<HTMLElement | null>(null)
// 卡片自身是容器查询容器，容器查询不能作用于容器本身，所以根级尺寸档由这里测量并标到 data-tier 上；
// 顺带随每秒走时重测，不依赖 ResizeObserver 等通知机制。
const tier = ref<'compact' | 'default' | 'wide' | 'large'>('default')
function measureTier() {
  const width = root.value?.offsetWidth ?? 0
  tier.value = width < 240 ? 'compact' : width < 420 ? 'default' : width < 560 ? 'wide' : 'large'
}
let stop: (() => void) | undefined
onMounted(() => {
  stop = subscribeClock(t => {
    now.value = t
    measureTier()
  })
  measureTier()
})
onBeforeUnmount(() => stop?.())

const format = computed(() => (props.config?.format === '12' ? '12' : '24'))
const parts = computed(() => timeParts(now.value, format.value))

// 指针角度与设计稿一致：时针含分钟偏移，秒针按秒跳变。
const hourAngle = computed(() => (now.value.getHours() % 12) * 30 + now.value.getMinutes() * 0.5)
const minuteAngle = computed(() => now.value.getMinutes() * 6 + now.value.getSeconds() * 0.1)
const secondAngle = computed(() => now.value.getSeconds() * 6)

// 城市设置只由世界时钟样式使用；未知 id 忽略，损坏或为空时回退到设计稿缺省三城。
const cities = computed(() => {
  const raw = props.config?.cities
  const ids = Array.isArray(raw)
    ? [...new Set(raw.filter((id): id is string => typeof id === 'string' && worldCity(id) !== undefined))].slice(0, 3)
    : []
  return (ids.length > 0 ? ids : [...DEFAULT_CITY_IDS]).map(id => {
    const city = worldCity(id)!
    return { ...city, time: zoneTime(now.value, city.zone), day: zoneDay(now.value, city.zone) }
  })
})

const digitalGreeting = computed(() => greeting(now.value.getHours()))
const digitalDate = computed(() => shortDate(now.value))
const analogLongDate = computed(() => longDate(now.value))
const analogWeekday = computed(() => longWeekday(now.value))
const flipLongDate = computed(() => flipDate(now.value))
const calendarMonth = computed(() => monthName(now.value))
const calendarWeekday = computed(() => longWeekday(now.value))
const calendarDay = computed(() => String(now.value.getDate()).padStart(2, '0'))
const calendarTime = computed(() =>
  format.value === '12' ? `${parts.value.meridiem} ${parts.value.hh}:${parts.value.mm}:${parts.value.ss}` : `${parts.value.hh}:${parts.value.mm}:${parts.value.ss}`)
const auroraLongDate = computed(() => auroraDate(now.value))
const worldHead = computed(() => `${cities.value.length} 座城市 · 同步更新`)

// 卡片名称只用于管理界面与无障碍标识，不渲染在卡面上；头部左侧按视觉基线显示样式固定标签。
const headLabel = computed(() => {
  switch (props.variant) {
    case 'analog': return '本地时间'
    case 'world': return '世界时间'
    case 'flip': return '翻页时钟'
    case 'calendar': return '今天的日期'
    case 'aurora': return '此刻 · 正好'
    default: return '每日时刻'
  }
})
</script>

<template>
  <article ref="root" class="tile clock" :class="`style-${variant}`" :data-tier="tier" :aria-label="`${title}时钟组件`">
    <span class="tile-background" aria-hidden="true"></span>
    <template v-if="variant === 'analog'">
      <div class="widget-head"><span class="head-label">{{ headLabel }}</span><span>● 实时走时</span></div>
      <div class="clock-face">
        <span class="dial-number n12">12</span><span class="dial-number n3">3</span><span class="dial-number n6">6</span><span class="dial-number n9">9</span>
        <span class="hand hour" :style="{ transform: `rotate(${hourAngle}deg)` }" />
        <span class="hand minute" :style="{ transform: `rotate(${minuteAngle}deg)` }" />
        <span class="hand second" :style="{ transform: `rotate(${secondAngle}deg)` }" />
        <span class="clock-pin" />
      </div>
      <div class="analog-bottom">
        <div class="analog-date"><strong>{{ analogLongDate }}</strong><span>{{ analogWeekday }}</span></div>
        <span class="analog-zone">24 小时制</span>
      </div>
    </template>

    <template v-else-if="variant === 'world'">
      <div class="widget-head"><span class="head-label">{{ headLabel }}</span><span>{{ worldHead }}</span></div>
      <div class="world-list">
        <div v-for="city in cities" :key="city.id" class="world-city">
          <div class="city-name">{{ city.name }}</div>
          <div class="city-zone">{{ city.subtitle }}</div>
          <div class="city-time">{{ city.time }}</div>
          <div class="city-day">{{ city.day }}</div>
        </div>
      </div>
    </template>

    <template v-else-if="variant === 'flip'">
      <div class="widget-head"><span class="head-label">{{ headLabel }}</span><span>{{ format === '12' ? '12 小时制' : '24 小时制' }}</span></div>
      <div class="flip-body">
        <span v-if="format === '12'" class="flip-meridiem">{{ parts.meridiem }}</span>
        <span class="flip-digit">{{ parts.hh }}</span><span class="flip-colon">:</span><span class="flip-digit">{{ parts.mm }}</span>
      </div>
      <div class="flip-foot"><span>{{ flipLongDate }}</span><span>每一秒都在前进</span></div>
    </template>

    <template v-else-if="variant === 'calendar'">
      <div class="widget-head"><span class="head-label">{{ headLabel }}</span><span>日历时钟</span></div>
      <div class="calendar-main">
        <div class="calendar-number">{{ calendarDay }}</div>
        <div class="calendar-detail">
          <div class="calendar-month">{{ calendarMonth }}</div>
          <div class="calendar-week">{{ calendarWeekday }}</div>
          <div class="calendar-time">{{ calendarTime }}</div>
        </div>
      </div>
      <div class="calendar-bottom">把平凡的日子，过得有光。</div>
    </template>

    <template v-else-if="variant === 'aurora'">
      <div class="widget-head"><span class="head-label">{{ headLabel }}</span><span>让时间慢一点</span></div>
      <div class="aurora-content">
        <div>
          <div class="aurora-time">{{ parts.hh }}<span class="colon">:</span>{{ parts.mm }}</div>
          <div class="aurora-date">{{ auroraLongDate }}<span v-if="format === '12'" class="aurora-meridiem">{{ parts.meridiem }}</span></div>
        </div>
        <div class="aurora-orb" />
      </div>
    </template>

    <!-- 轻盈数字是默认样式，未知变体也回退到这里，避免空卡片。 -->
    <template v-else>
      <div class="widget-head"><span class="head-label">{{ headLabel }}</span><span>此刻 · 正在发生</span></div>
      <div class="digital-content">
        <div class="digital-time">{{ parts.hh }}<span class="colon">:</span>{{ parts.mm }}</div>
        <div class="digital-right">
          <div class="digital-meridiem" v-if="format === '12'">{{ parts.meridiem }}</div>
          <div class="digital-seconds"><span>{{ parts.ss }}</span> 秒</div>
          <div class="digital-date">{{ digitalDate }}</div>
          <div class="digital-greeting">{{ digitalGreeting }}</div>
        </div>
      </div>
    </template>
  </article>
</template>
