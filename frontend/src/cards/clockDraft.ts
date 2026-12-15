import type { CardDraft } from '../app/api'
import { WORLD_CITIES } from './clockTime'
import { CARD_TITLE_LIMIT } from './linkDraft'
import { codePointLength } from './linkNavigation'

export const MAX_CLOCK_CITIES = 3

// 设置项随样式变化：数字类样式提供 12/24 小时制，世界时钟提供城市多选，经典指针无设置。
// 保存时只提交当前样式相关的键；切换样式后未再选中的设置不随卡保存。
const FORMAT_STYLES = new Set(['digital', 'flip', 'calendar', 'aurora'])

export function buildClockDraft(input: { title: string; style: string; format: string; cities: string[] }):
  { draft: CardDraft } | { error: string } {
  const title = input.title.trim()
  if (!title || codePointLength(title) > CARD_TITLE_LIMIT || /[\p{Cc}\p{Cs}]/u.test(title)) {
    return { error: `请输入有效的卡片名称，不超过 ${CARD_TITLE_LIMIT} 个字符。` }
  }
  const config: Record<string, unknown> = {}
  if (FORMAT_STYLES.has(input.style)) {
    if (input.format !== '24' && input.format !== '12') return { error: '请选择 24 或 12 小时制。' }
    config.format = input.format
  }
  if (input.style === 'world') {
    // 去重并过滤未知 id；世界城市必须仍剩 1–3 个，不足时提示而不静默补充。
    const seen = [...new Set(input.cities)].filter(id => WORLD_CITIES.some(city => city.id === id))
    if (seen.length < 1 || seen.length > MAX_CLOCK_CITIES) {
      return { error: `请选择 1–${MAX_CLOCK_CITIES} 个世界城市。` }
    }
    config.cities = seen
  }
  return { draft: { title, style: input.style, config } }
}
