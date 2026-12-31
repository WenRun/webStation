<script setup lang="ts">
import { computed, provide } from 'vue'
import type { CardTemplate, WeatherData } from '../app/api'
import { cardView } from './views'
import { weatherPreviewKey } from './weatherRuntime'
import { appearanceInlineStyle } from './appearance'

const props = defineProps<{ template: CardTemplate }>()
// 即使父画布启用了草稿取数，目录始终使用本地示例，不请求定位或天气服务。
provide(weatherPreviewKey, false)
const weather: WeatherData = {
  temperature: 23, feels: 24, humidity: 58, wind: 2, code: 1, day: true,
  hours: [0, 1, 2, 2, 3, 3, 61].map((code, i) => ({ time: '2026-06-01T' + (12 + i) + ':00', code, temperature: 25 - i, precipitation: 10 })),
  days: [1, 0, 2, 61, 3, 1, 0].map((code, i) => ({ date: '2026-06-0' + (i + 1), code, min: 15 + i % 4,
    max: 26 - i % 3, sunrise: '2026-06-01T05:12', sunset: '2026-06-01T18:48', daylight: 48960 })),
  air: { aqi: 38, pm25: 12 }, alerts: [{ title: '预警示例', description: '此处显示预警内容' }],
}
const sampleConfig = computed(() => props.template.type === 'weather'
  ? { city: '示例', ...props.template.defaultConfig } : props.template.defaultConfig ?? {})
const extra = computed(() => props.template.type === 'weather' ? { sample: weather }
  : props.template.type === 'search' ? { interactive: false } : {})
</script>
<template>
  <span class="template-preview" inert aria-hidden="true">
    <span class="sample-stage">
      <component :is="cardView(template.type)" :title="template.name" :variant="template.defaultStyle"
        :config="sampleConfig" v-bind="extra"
        :style="appearanceInlineStyle(template.defaultAppearance ?? undefined)" />
    </span>
  </span>
</template>
<style scoped>
.template-preview { display:block; container-type:inline-size; overflow:hidden; border-radius:8px; width:100%; aspect-ratio: 1.7; background:linear-gradient(130deg,#dae9e2,#ecf0f7); pointer-events:none; }
.sample-stage { display:block; width:340px; height:200px; transform-origin:0 0; transform:scale(tan(atan2(100cqw, 340px))); }
</style>
