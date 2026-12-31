import type { Component } from 'vue'
import { lazyCardComponent } from './componentLoader'

// 首页启动只带注册入口，实际显示某类型时才下载该类型的 View。
const views = new Map<string, Component>([
  ['link', lazyCardComponent(() => import('./LinkCardView.vue'))],
  ['weather', lazyCardComponent(() => import('./WeatherCardView.vue'))],
  ['clock', lazyCardComponent(() => import('./ClockCardView.vue'))],
  ['search', lazyCardComponent(() => import('./SearchCardView.vue'))],
])

export const cardView = (type: string) => views.get(type)
