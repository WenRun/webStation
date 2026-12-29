<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { CardNavigation } from './linkNavigation'
import { DEFAULT_SEARCH_ENGINE, SEARCH_ENGINES, normalizeSearchEngine, searchDestination } from './searchNavigate'
import './search.css'
import '../styles/tile.css'

// 首页、访客页和编辑画布共用的搜索框卡片；关键词在浏览器端直接提交给所选引擎，
// 不经过服务器。title 是卡片名称，只进 aria 标识；navigation 由链接卡使用，
// 搜索卡声明仅为避免它被透传成 DOM 属性。编辑弹窗的样式预览传 interactive=false，
// 预览里回车或点击都只聚焦、不真正跳转。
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

// 引擎设置损坏或缺省时回落默认引擎，访客页与主人页行为一致。
const engine = computed(() => normalizeSearchEngine(props.config?.engine))
const engineName = computed(() => SEARCH_ENGINES.find(candidate => candidate.id === engine.value)?.name ?? '')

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
    <form class="search-form" role="search" @submit.prevent="onSubmit">
      <div class="search-field">
        <span v-if="engine === 'google'" class="search-engine-icon" :aria-label="`${engineName}搜索引擎`">
          <svg viewBox="0 0 48 48" role="img" aria-hidden="true">
            <path fill="#4285F4" d="M43.6 24.5c0-1.4-.1-2.8-.4-4.1H24v7.8h11c-.5 2.5-1.9 4.6-4.1 6v5.1h6.6c3.9-3.6 6.1-8.8 6.1-14.8Z" />
            <path fill="#34A853" d="M24 44c5.5 0 10.1-1.8 13.5-4.8l-6.6-5.1c-1.8 1.2-4.1 2-6.9 2-5.3 0-9.8-3.6-11.4-8.4H5.8v5.3C9.2 39.6 16 44 24 44Z" />
            <path fill="#FBBC05" d="M12.6 27.7c-.4-1.2-.7-2.4-.7-3.7s.2-2.5.7-3.7V15H5.8C4.4 17.7 3.6 20.8 3.6 24s.8 6.3 2.2 9l6.8-5.3Z" />
            <path fill="#EA4335" d="M24 11.2c3 0 5.7 1 7.8 3.1l5.8-5.8C34.1 5.2 29.5 3.4 24 3.4c-8 0-14.8 4.4-18.2 11.6l6.8 5.3c1.6-4.8 6.1-9.1 11.4-9.1Z" />
          </svg>
        </span>
        <span v-else class="search-engine-icon" :aria-label="`${engineName}搜索引擎`">
          <span class="search-engine-badge" :class="`engine-${engine}`" aria-hidden="true">{{
            engine === 'bing' ? 'b' : engine === 'baidu' ? '百' : 'D'
          }}</span>
        </span>
        <input
          ref="input"
          v-model="query"
          name="q"
          type="search"
          placeholder="搜索网页或输入关键词"
          autocomplete="off"
          :aria-label="'搜索网页或输入关键词'"
        >
        <button class="search-submit" type="submit" aria-label="搜索">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true">
            <circle cx="10.8" cy="10.8" r="6.8" />
            <path d="m16 16 4.5 4.5" />
          </svg>
        </button>
      </div>
    </form>
  </article>
</template>
