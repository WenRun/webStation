import type { CardDraft } from '../app/api'
import { CARD_TITLE_LIMIT } from './linkDraft'
import { codePointLength } from './linkNavigation'
import { MAX_ENGINES, QUERY_TOKEN, validEngine, validSearchConfig, type SearchConfig, type SearchEngine } from './searchNavigate'

export function buildEngine(input: SearchEngine): { engine: SearchEngine } | { error: string } {
  const name = input.name.trim()
  if (!name || codePointLength(name) > 32 || /[\p{Cc}\p{Cs}]/u.test(name)) return { error: '请填写引擎名称，最多 32 个字符。' }
  const url = input.url.trim()
  const engine = { name, icon: input.icon, url: url.endsWith('=') && !url.includes(QUERY_TOKEN) ? url + QUERY_TOKEN : url }
  if (!validEngine(engine)) return { error: '请填写有效的 HTTP(S) 搜索地址，在路径或查询参数中使用一次 {query}，不能包含账号或密码。' }
  return { engine }
}

export function buildSearchDraft(input: { title: string; style: string } & SearchConfig):
  { draft: CardDraft } | { error: string } {
  const title = input.title.trim()
  if (!title || codePointLength(title) > CARD_TITLE_LIMIT || /[\p{Cc}\p{Cs}]/u.test(title)) {
    return { error: `请输入有效的卡片名称，不超过 ${CARD_TITLE_LIMIT} 个字符。` }
  }
  if (!validSearchConfig(input)) return { error: `请配置 1–${MAX_ENGINES} 个有效引擎并选择默认引擎。` }
  const engines = input.engines.map(({ name, url, icon }) => ({ name, url, icon }))
  return { draft: { title, style: input.style, config: { engines, defaultEngine: input.defaultEngine } } }
}
