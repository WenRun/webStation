import type { CardDraft } from '../app/api'
import { CARD_TITLE_LIMIT } from './linkDraft'
import { codePointLength } from './linkNavigation'
import { SEARCH_ENGINES } from './searchNavigate'

// 搜索框只有单一浅色样式，设置项只有引擎选择；保存时配置只带 engine 一个键，
// 与后端 SearchCardPlugin.normalize 的联合白名单一致。
const ENGINE_IDS = new Set(SEARCH_ENGINES.map(engine => engine.id))

export function buildSearchDraft(input: { title: string; style: string; engine: string }):
  { draft: CardDraft } | { error: string } {
  const title = input.title.trim()
  if (!title || codePointLength(title) > CARD_TITLE_LIMIT || /[\p{Cc}\p{Cs}]/u.test(title)) {
    return { error: `请输入有效的卡片名称，不超过 ${CARD_TITLE_LIMIT} 个字符。` }
  }
  if (!ENGINE_IDS.has(input.engine)) {
    return { error: '请从预置列表中选择搜索引擎。' }
  }
  return { draft: { title, style: input.style, config: { engine: input.engine } } }
}
