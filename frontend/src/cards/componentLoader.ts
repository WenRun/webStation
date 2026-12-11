import { defineAsyncComponent, defineComponent, h, type Component } from 'vue'

const unavailable = defineComponent({
  inheritAttrs: false,
  setup: () => () => h('p', { role: 'alert' }, '卡片组件暂时无法加载，请刷新页面重试。'),
})

export const lazyCardComponent = (loader: () => Promise<{ default: Component }>) =>
  defineAsyncComponent({ loader, errorComponent: unavailable })
