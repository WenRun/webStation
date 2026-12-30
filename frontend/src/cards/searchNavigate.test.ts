import { describe, expect, it } from 'vitest'
import { defaultSearchConfig, looksLikeAddress, nextEngineIndex, readSearchConfig, searchDestination, validSearchUrl } from './searchNavigate'

const google = defaultSearchConfig().engines[0]!
const baidu = defaultSearchConfig().engines[1]!

describe('搜索框跳转', () => {
  it('按配置顺序循环切换引擎', () => {
    expect([0, 1, 2].map(index => nextEngineIndex(index, 3))).toEqual([1, 2, 0])
    expect(nextEngineIndex(0, 1)).toBe(0)
  })
  it('新卡与损坏配置只显示 Google 和百度，卡片间不共享可编辑列表', () => {
    const a = readSearchConfig()
    expect(a.engines.map(item => item.name)).toEqual(['Google', '百度'])
    expect(a.defaultEngine).toBe(0)
    a.engines[0]!.name = '新名称'
    expect(readSearchConfig({ defaultEngine: 8, engines: a.engines })).toEqual(defaultSearchConfig())
    expect(google.name).toBe('Google')
  })

  it('按模板编码关键词，不改变其他参数或片段', () => {
    expect(searchDestination(google, '  网页搜索  ')).toBe('https://www.google.com/search?q=%E7%BD%91%E9%A1%B5%E6%90%9C%E7%B4%A2')
    expect(searchDestination(baidu, '天气')).toBe('https://www.baidu.com/s?wd=%E5%A4%A9%E6%B0%94')
    expect(searchDestination({ ...google, url: 'https://docs.test/find/{query}?lang=zh#top' }, 'a &+?#/'))
      .toBe('https://docs.test/find/a%20%26%2B%3F%23%2F?lang=zh#top')
  })

  it('不允许未知协议、凭据、错误端口和歧义占位符', () => {
    for (const url of ['javascript:{query}', '//a.test/{query}', 'https://a:b@a.test/{query}', 'https://{query}.test/',
      'https://a.test:70000/{query}', 'https://a.test/#{query}', 'https://a.test/', 'https://a.test/{query}?q={query}']) {
      expect(validSearchUrl(url)).toBe(false)
      expect(searchDestination({ ...google, url }, '关键词')).toBeNull()
    }
  })

  it('域名直接打开，省略协议时补 https，空输入不跳转', () => {
    expect(searchDestination(google, 'example.com')).toBe('https://example.com')
    expect(searchDestination(baidu, 'example.test:8080/a?b=1#锚点')).toBe('https://example.test:8080/a?b=1#锚点')
    expect(searchDestination(google, 'http://example.com')).toBe('http://example.com')
    expect(searchDestination(google, 'https://docs.example.com/guide/?x=1')).toBe('https://docs.example.com/guide/?x=1')
    expect(looksLikeAddress('localhost')).toBe(false)
    expect(searchDestination(google, 'example.com 路径')).toBe('https://www.google.com/search?q=example.com%20%E8%B7%AF%E5%BE%84')
    expect(searchDestination(google, '   ')).toBeNull()
  })
})
