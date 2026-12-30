<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { CardNavigation } from './linkNavigation'
import { nextEngineIndex, readSearchConfig, searchDestination } from './searchNavigate'
import SearchEngineIcon from './SearchEngineIcon.vue'
import '../styles/tile.css'

// 首页、访客页和编辑画布共用的搜索框卡片；关键词在浏览器端直接提交给所选引擎，
// 不经过服务器。title 是卡片名称，只进 aria 标识；navigation 由链接卡使用，
// 搜索卡声明仅为避免它被透传成 DOM 属性。编辑弹窗的样式预览传 interactive=false，
// 预览不嵌套表单，也不能触发外层保存。
const props = withDefaults(defineProps<{
  title: string
  variant: string
  config?: Record<string, unknown>
  navigation?: CardNavigation
  interactive?: boolean
}>(), { interactive: true })

const root = ref<HTMLElement | null>(null)
const query = ref('')
const input = ref<HTMLInputElement | null>(null)
// 卡片是容器查询容器，容器查询不能作用于容器本身，宽度档交给 @container 处理；
// 高度档（单行/矮/高）由这里测量并标到 data-tier 上。
// 与时钟卡同因弃用 ResizeObserver（本机 WebView 不触发其回调）：
// 挂载即测一次，之后随低频定时重测，跟随画布里的拖拽缩放。
const tier = ref<'compact' | 'row' | 'tall'>('row')
function measureTier() {
  const height = root.value?.offsetHeight ?? 0
  // 首页一行约 72px、两行约 157px、四行约 324px：120 以下单行档，240 以上高档（对应原型 4×2）。
  tier.value = height >= 240 ? 'tall' : height >= 120 ? 'row' : 'compact'
}
let timer: number | undefined
onMounted(() => {
  measureTier()
  timer = window.setInterval(measureTier, 1000)
})
onBeforeUnmount(() => window.clearInterval(timer))

// 首页临时切换只作用于当前实例，重载后按卡片保存的默认项显示。
const settings = computed(() => readSearchConfig(props.config))
const selected = ref(0)
watch(settings, value => { selected.value = value.defaultEngine }, { immediate: true })
const engine = computed(() => settings.value.engines[selected.value]!)
const nextEngine = computed(() => settings.value.engines[nextEngineIndex(selected.value, settings.value.engines.length)]!)
function cycleEngine() {
  if (props.interactive) selected.value = nextEngineIndex(selected.value, settings.value.engines.length)
}

// 空输入只聚焦不跳转；网址直达与引擎映射都在 searchNavigate.ts 纯函数里。
// 表单提交无法像链接卡那样用 <a rel> 声明式断开 opener，window.open 的
// noopener,noreferrer 特性与其语义一致，同样防止新页面反向操控本站。
function onSubmit() {
  const destination = searchDestination(engine.value, query.value)
  if (!destination || !props.interactive) {
    input.value?.focus()
    return
  }
  window.open(destination, '_blank', 'noopener,noreferrer')
}
</script>

<template>
  <article ref="root" class="tile search" :class="`style-${variant}`" :data-tier="tier" :aria-label="`${title}搜索组件`">
    <span class="tile-background" aria-hidden="true"></span>
    <component :is="interactive ? 'form' : 'div'" class="search-form" role="search" @submit.prevent="onSubmit">
      <div class="search-field">
        <button v-if="settings.engines.length > 1" class="engine-switch" type="button" :disabled="!interactive"
          :title="`当前 ${engine.name}，点击切换至 ${nextEngine.name}`" :aria-label="`当前 ${engine.name}，切换至 ${nextEngine.name}`" @click="cycleEngine">
          <SearchEngineIcon :engine="engine" />
        </button>
        <span v-else class="engine-switch" :title="engine.name"><SearchEngineIcon :engine="engine" /></span>
        <input
          ref="input"
          v-model="query"
          :disabled="!interactive"
          name="q"
          type="search"
          :placeholder="`用${engine.name}搜索或输入网址`"
          autocomplete="off"
          :aria-label="'搜索网页或输入关键词'"
        >
        <button class="search-submit" :disabled="!interactive" type="submit" aria-label="搜索">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
            <circle cx="10.8" cy="10.8" r="6.8" />
            <path d="m16 16 4.5 4.5" />
          </svg>
        </button>
      </div>
    </component>
  </article>
</template>
