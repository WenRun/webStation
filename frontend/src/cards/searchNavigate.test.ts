import { describe, expect, it } from 'vitest'
import { DEFAULT_SEARCH_ENGINE, looksLikeAddress, normalizeSearchEngine, searchDestination } from './searchNavigate'

describe('搜索框跳转', () => {
  it('未知或损坏的引擎回落默认 google', () => {
    expect(normalizeSearchEngine('baidu')).toBe('baidu')
    expect(normalizeSearchEngine('360')).toBe(DEFAULT_SEARCH_ENGINE)
    expect(normalizeSearchEngine(undefined)).toBe(DEFAULT_SEARCH_ENGINE)
    expect(normalizeSearchEngine(42)).toBe(DEFAULT_SEARCH_ENGINE)
  })

  it('按引擎与参数名构造搜索地址，查询会被正确编码', () => {
    expect(searchDestination('google', '  网页搜索  ')).toBe('https://www.google.com/search?q=%E7%BD%91%E9%A1%B5%E6%90%9C%E7%B4%A2')
    expect(searchDestination('bing', 'news')).toBe('https://www.bing.com/search?q=news')
    expect(searchDestination('baidu', '天气')).toBe('https://www.baidu.com/s?wd=%E5%A4%A9%E6%B0%94')
    expect(searchDestination('duck', 'vitest')).toBe('https://duckduckgo.com/?q=vitest')
    expect(searchDestination('unknown-engine', 'vitest')).toBe('https://www.google.com/search?q=vitest')
  })

  it('形如域名的输入直达网址，省略协议时补 https', () => {
    expect(searchDestination('google', 'example.com')).toBe('https://example.com')
    expect(searchDestination('baidu', 'example.test:8080/a?b=1#锚点')).toBe('https://example.test:8080/a?b=1#锚点')
    expect(searchDestination('bing', 'http://example.com')).toBe('http://example.com')
    expect(searchDestination('bing', 'https://docs.example.com/guide/?x=1')).toBe('https://docs.example.com/guide/?x=1')
  })

  it('不像网址的输入仍走搜索引擎，空输入返回 null', () => {
    // 中文域名、单词、含空格的短语都不算网址。
    expect(searchDestination('google', '例子.测试')).toBe('https://www.google.com/search?q=%E4%BE%8B%E5%AD%90.%E6%B5%8B%E8%AF%95')
    expect(looksLikeAddress('localhost')).toBe(false)
    expect(searchDestination('google', 'localhost')).toBe('https://www.google.com/search?q=localhost')
    expect(searchDestination('google', 'example.com 路径')).toBe('https://www.google.com/search?q=example.com+%E8%B7%AF%E5%BE%84')
    expect(searchDestination('google', '   ')).toBeNull()
  })
})
