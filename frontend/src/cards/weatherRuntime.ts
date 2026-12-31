import { loadCardWeather, type WeatherData } from '../app/api'
import type { InjectionKey } from 'vue'

// 编辑画布和表单预览使用草稿配置取数，不依赖已保存的卡片编号。
export const weatherPreviewKey: InjectionKey<boolean> = Symbol('weather-preview')

// 同一轮挂载合并请求，单卡卸载后忽略返回值。
type Listener = (data: WeatherData | null) => void
const pending = new Map<boolean, Map<string, Listener[]>>()
let scheduled = false
export function requestWeather(id: string, personal: boolean, listener: Listener) {
  let group = pending.get(personal)
  if (!group) { group = new Map(); pending.set(personal, group) }
  const listeners = group.get(id) ?? []
  listeners.push(listener)
  group.set(id, listeners)
  if (!scheduled) {
    scheduled = true
    queueMicrotask(() => {
      scheduled = false
      const batches = [...pending]
      pending.clear()
      for (const [mode, entries] of batches) {
        const ids = [...entries.keys()]
        for (let i = 0; i < ids.length; i += 40) {
          const batch = ids.slice(i, i + 40)
          void loadCardWeather(batch, mode).then(
            data => batch.forEach(key => entries.get(key)?.forEach(fn => fn(data[key] ?? null))),
            () => batch.forEach(key => entries.get(key)?.forEach(fn => fn(null))))
        }
      }
    })
  }
}
