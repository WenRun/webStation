import { codePointLength, safeHttpLink } from './linkNavigation'

export interface SearchEngine {
  name: string
  url: string
  icon: string
}

export interface SearchConfig {
  engines: SearchEngine[]
  defaultEngine: number
}

export const MAX_ENGINES = 8
export const ICON_SIZE = 32
export const QUERY_TOKEN = '{query}'

// 点击按配置顺序切换，最后一项回到第一项。
export function nextEngineIndex(current: number, count: number): number {
  return count > 0 ? (current + 1) % count : 0
}

export function defaultSearchConfig(): SearchConfig {
  return {
    defaultEngine: 0,
    engines: [
      { name: 'Google', url: 'https://www.google.com/search?q={query}', icon: 'google' },
      { name: '百度', url: 'https://www.baidu.com/s?wd={query}', icon: 'baidu' },
    ],
  }
}

// 只允许在路径或查询中插入一次关键词，防止输入改变目标域名、端口或凭据。
export function validSearchUrl(value: string): boolean {
  const [prefix, suffix, extra] = value.split(QUERY_TOKEN)
  if (!prefix || suffix === undefined || extra !== undefined || !/^https?:\/\/[^/?#]+[/?]/i.test(prefix)
      || prefix.includes('#') || /[{}<>"`|^]/.test(prefix + suffix) || new TextEncoder().encode(value).length > 2048) return false
  return !!safeHttpLink(prefix + 'x' + suffix)
}

export function validEngine(value: unknown): value is SearchEngine {
  if (!value || typeof value !== 'object') return false
  const { name, url, icon } = value as Partial<SearchEngine>
  return typeof name === 'string' && !!name.trim() && codePointLength(name) <= 32 && !/[\p{Cc}\p{Cs}]/u.test(name)
    && typeof url === 'string' && validSearchUrl(url)
    && typeof icon === 'string' && (['auto', 'google', 'baidu'].includes(icon) || /^rgba:[A-Za-z0-9+/]{5462}==$/.test(icon))
}

export function validSearchConfig(value: Partial<SearchConfig>): value is SearchConfig {
  const { engines, defaultEngine } = value
  return Array.isArray(engines) && engines.length > 0 && engines.length <= MAX_ENGINES && engines.every(validEngine)
    && typeof defaultEngine === 'number' && Number.isInteger(defaultEngine) && defaultEngine >= 0 && defaultEngine < engines.length
}

export function readSearchConfig(config?: Record<string, unknown>): SearchConfig {
  if (!config || !validSearchConfig(config)) return defaultSearchConfig()
  // 表单可独立编辑、删除行，不允许改动已保存快照。
  return { defaultEngine: config.defaultEngine, engines: config.engines.map(({ name, url, icon }) => ({ name, url, icon })) }
}

const ADDRESS_PATTERN = /^(https?:\/\/)?([\w-]+\.)+[a-z]{2,}([/:?#]|$)/i

export function looksLikeAddress(query: string): boolean {
  return !/\s/.test(query) && ADDRESS_PATTERN.test(query)
}

export function searchDestination(engine: SearchEngine, rawQuery: string): string | null {
  const query = rawQuery.trim()
  if (!query) return null
  if (looksLikeAddress(query)) return /^https?:\/\//i.test(query) ? query : `https://${query}`
  if (!validSearchUrl(engine.url)) return null
  return engine.url.replace(QUERY_TOKEN, encodeURIComponent(query))
}
