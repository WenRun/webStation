// 搜索框的跳转规则：引擎为平台预置白名单，不接受自定义引擎或搜索接口地址。
// 与后端 SearchCardPlugin 的引擎白名单、原型 bindSearchInteractions 的映射保持同一份语义。

export interface SearchEngine {
  id: string
  name: string
  base: string
  param: string
}

// 顺序即编辑器选项顺序；Google 为默认引擎。
export const SEARCH_ENGINES: readonly SearchEngine[] = [
  { id: 'google', name: 'Google', base: 'https://www.google.com/search', param: 'q' },
  { id: 'bing', name: '必应', base: 'https://www.bing.com/search', param: 'q' },
  { id: 'baidu', name: '百度', base: 'https://www.baidu.com/s', param: 'wd' },
  { id: 'duck', name: 'DuckDuckGo', base: 'https://duckduckgo.com/', param: 'q' },
]

export const DEFAULT_SEARCH_ENGINE = 'google'

const ENGINE_IDS = new Set(SEARCH_ENGINES.map(engine => engine.id))

// 配置损坏或缺失时回落默认引擎，访客页与主人页行为一致。
export function normalizeSearchEngine(value: unknown): string {
  return typeof value === 'string' && ENGINE_IDS.has(value) ? value : DEFAULT_SEARCH_ENGINE
}

// 网址直达：输入形如域名（可带协议、端口、路径、查询或锚点）且不含空白时，
// 不经搜索引擎、直接新标签打开该网址；其余一律按所选引擎搜索。
const ADDRESS_PATTERN = /^(https?:\/\/)?([\w-]+\.)+[a-z]{2,}([/:?#]|$)/i

export function looksLikeAddress(query: string): boolean {
  return !/\s/.test(query) && ADDRESS_PATTERN.test(query)
}

export function searchDestination(engineId: string, rawQuery: string): string | null {
  const query = rawQuery.trim()
  if (!query) return null
  if (looksLikeAddress(query)) {
    return /^https?:\/\//i.test(query) ? query : `https://${query}`
  }
  const engine = SEARCH_ENGINES.find(candidate => candidate.id === normalizeSearchEngine(engineId))!
  const url = new URL(engine.base)
  url.searchParams.set(engine.param, query)
  return url.toString()
}
