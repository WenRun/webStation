import { type Component } from 'vue'
import { lazyCardComponent } from './componentLoader'

// 后台表单不被首页引用；同一类型的实例复用各自的异步模块。
const editors = new Map<string, Component>([
  ['link', lazyCardComponent(() => import('./LinkCardEditor.vue'))],
  ['weather', lazyCardComponent(() => import('./WeatherCardEditor.vue'))],
  ['clock', lazyCardComponent(() => import('./ClockCardEditor.vue'))],
  ['search', lazyCardComponent(() => import('./SearchCardEditor.vue'))],
])

export { cardView } from './views'
export const cardEditor = (type: string) => editors.get(type)
