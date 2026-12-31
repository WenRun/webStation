<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, reactive, ref, watch, type Component } from 'vue'
import { locateWeatherCity, searchWeatherLocations, type CardDraft, type CardTemplate, type WeatherLocation } from '../app/api'
import { CARD_TITLE_LIMIT, codePointLength } from './linkDraft'
import { useAutomaticCardDraft } from './useAutomaticCardDraft'
import { weatherPreviewKey } from './weatherRuntime'

provide(weatherPreviewKey, true)

const props = defineProps<{ guest?: boolean; auto?: boolean; definition: CardTemplate; initial: CardDraft; preview?: Component; disabled: boolean; stale: boolean; formId: string }>()
const emit = defineEmits<{ save: [draft: CardDraft]; validity: [valid: boolean] }>()
const initial = props.initial.config
const fields = reactive({
  title: props.initial.title, style: props.initial.style,
  unit: initial.unit === 'F' ? 'F' : 'C',
  unresolvedCity: typeof initial.city === 'string' && typeof initial.latitude !== 'number' ? initial.city : '',
  location: typeof initial.city === 'string' && typeof initial.latitude === 'number' && typeof initial.longitude === 'number'
    ? { city: initial.city, latitude: initial.latitude, longitude: initial.longitude } as WeatherLocation : null as WeatherLocation | null,
})
const query = ref('')
const results = ref<WeatherLocation[]>([])
const searching = ref(false)
const searchMessage = ref('')
const locating = ref(false)
const locationMessage = ref('')
const validation = ref('')
let sequence = 0
let locationSequence = 0
let locationRequest: AbortController | undefined
function cancelLocation() {
  locationSequence++
  locationRequest?.abort()
  if (locating.value) locationMessage.value = ''
  locating.value = false
}
// 用户开始手动选择时，迟到的定位结果不得覆盖用户输入。
watch([query, () => fields.location, () => fields.unresolvedCity], cancelLocation)

function locateCity() {
  if (locating.value) return
  if (!navigator.geolocation || !window.isSecureContext) {
    locationMessage.value = '当前环境无法定位，请手动搜索城市。'
    return
  }
  const seq = ++locationSequence
  locating.value = true
  locationMessage.value = '正在获取位置，请允许浏览器定位。'
  navigator.geolocation.getCurrentPosition(async position => {
    if (seq !== locationSequence) return
    locationRequest = new AbortController()
    try {
      const cities = await locateWeatherCity(position.coords.latitude, position.coords.longitude, locationRequest.signal)
      if (seq !== locationSequence) return
      const city = cities[0]
      if (city) {
        fields.location = city
        fields.unresolvedCity = ''
        locationMessage.value = '已选中当前位置附近的城市。'
      } else locationMessage.value = '未找到城市，请手动搜索或检查和风天气配置。'
    } catch {
      if (seq === locationSequence) locationMessage.value = '城市定位失败，请手动搜索。'
    } finally {
      if (seq === locationSequence) locating.value = false
    }
  }, () => {
    if (seq !== locationSequence) return
    locating.value = false
    locationMessage.value = '定位未获授权或暂时不可用，请手动搜索城市。'
  }, { enableHighAccuracy: false, timeout: 10000, maximumAge: 300000 })
}
onMounted(() => { if (!fields.location && !fields.unresolvedCity) locateCity() })
onBeforeUnmount(() => { cancelLocation(); sequence++ })
async function search() {
  const q = query.value.trim()
  if (!q || searching.value) return
  const seq = ++sequence
  searching.value = true
  searchMessage.value = ''
  results.value = []
  try {
    const data = await searchWeatherLocations(q)
    if (seq !== sequence) return
    results.value = data
    if (!data.length) searchMessage.value = '未找到城市。请检查名称或联系管理员确认天气服务已启用。'
  } catch {
    if (seq === sequence) searchMessage.value = '城市搜索暂时不可用。'
  } finally { if (seq === sequence) searching.value = false }
}
function build(): { draft: CardDraft } | { error: string } {
  const title = fields.title.trim()
  if (!title || codePointLength(title) > CARD_TITLE_LIMIT || /[\p{Cc}\p{Cs}]/u.test(title)) return { error: '请输入有效的卡片名称。' }
  const city = fields.location?.city ?? fields.unresolvedCity
  if (!city || codePointLength(city) > 64 || /[\p{Cc}\p{Cs}]/u.test(city)) return { error: '请搜索并选择城市，或保存城市名称。' }
  const location = fields.location
  const place = location && !location.lookupOnly && location.latitude != null && location.longitude != null
    ? { city, latitude: location.latitude, longitude: location.longitude } : { city }
  return { draft: { title, style: fields.style, config: { ...place, unit: fields.unit } } }
}
useAutomaticCardDraft(() => props.auto, () => props.disabled || props.stale, build, validation,
  draft => emit('save', draft), valid => emit('validity', valid))
function saveCityName() {
  const city = query.value.trim()
  if (!city || codePointLength(city) > 64 || /[\p{Cc}\p{Cs}]/u.test(city)) return
  fields.location = null
  fields.unresolvedCity = city
}
const previewConfig = computed(() => ({ ...(fields.location ?? { city: fields.unresolvedCity }), unit: fields.unit }))
function save() {
  if (props.disabled || props.stale) return
  const result = build()
  validation.value = 'error' in result ? result.error : ''
  if ('draft' in result) emit('save', result.draft)
}
</script>
<template>
  <form :id="formId" class="clock-form" method="post" @submit.prevent="save">
    <label class="field">卡片名称
      <input v-model="fields.title" :maxlength="CARD_TITLE_LIMIT * 2" required :disabled="disabled" :readonly="stale" />
    </label>
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>天气类型</legend>
      <div class="card-style-options">
        <label v-for="option in definition.styles" :key="option.id">
          <input v-model="fields.style" type="radio" :value="option.id" /><span class="card-swatch">{{ option.label }}</span>
        </label>
      </div>
    </fieldset>
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>城市</legend>
      <button type="button" class="button" :disabled="locating" @click="locateCity">{{ locating ? '定位中' : '定位当前城市' }}</button>
      <p class="small-note">新建时请求浏览器定位。授权后将约 0.01 度精度的坐标发送给和风查询城市，不保存设备坐标。</p>
      <p v-if="locationMessage" class="small-note" role="status">{{ locationMessage }}</p>
      <label class="field">搜索城市
        <input v-model="query" maxlength="64" autocomplete="off" @keydown.enter.prevent="search" />
      </label>
      <button type="button" class="button" :disabled="searching || !query.trim()" @click="search">{{ searching ? '搜索中' : '搜索城市' }}</button>
      <button type="button" class="button" :disabled="!query.trim()" @click="saveCityName">仅保存城市名称</button>
      <p v-if="searchMessage" class="small-note" role="status">{{ searchMessage }}</p>
      <div class="card-style-options">
        <label v-for="location in results" :key="location.city + ',' + location.latitude + ',' + location.longitude">
          <input v-model="fields.location" type="radio" :value="location" /><span class="card-swatch">{{ location.city }}</span>
        </label>
      </div>
      <p class="small-note">已选城市：{{ fields.location?.city ?? (fields.unresolvedCity || '未选择') }}。和风城市在取数时按名称及行政区解析。搜索词会发送给天气服务。</p>
      <p v-if="guest" class="small-note">发布后，访客可以看到该城市及天气信息。</p>
    </fieldset>
    <fieldset class="card-styles" :disabled="disabled || stale">
      <legend>温度单位</legend>
      <div class="card-style-options">
        <label><input v-model="fields.unit" type="radio" value="C" /><span class="card-swatch">摄氏度 °C</span></label>
        <label><input v-model="fields.unit" type="radio" value="F" /><span class="card-swatch">华氏度 °F</span></label>
      </div>
    </fieldset>
    <div v-if="preview" class="card-preview" role="group" aria-label="卡片预览">
      <small>卡片预览</small>
      <component :is="preview" :title="fields.title || definition.name" :variant="fields.style" :config="previewConfig" />
    </div>
    <p v-if="validation" class="form-error" role="alert">{{ validation }}</p>
  </form>
</template>
