import { defineAsyncComponent, defineComponent, h, type Component } from 'vue'

const unavailable = defineComponent({
  setup: () => () => h('p', { role: 'alert' }, '卡片组件暂时无法加载，请刷新页面重试。'),
})

// 展示与表单分开加载；将来首页只依赖 View，不加载后台表单。
const views = new Map<string, Component>([
  ['link', defineAsyncComponent({ loader: () => import('./LinkCardView.vue'), errorComponent: unavailable })],
])
const editors = new Map<string, Component>([
  ['link', defineAsyncComponent({ loader: () => import('./LinkCardEditor.vue'), errorComponent: unavailable })],
])

export const cardView = (type: string) => views.get(type)
export const cardEditor = (type: string) => editors.get(type)
