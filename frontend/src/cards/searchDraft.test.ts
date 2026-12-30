import { describe, expect, it } from 'vitest'
import { defaultSearchConfig, readSearchConfig } from './searchNavigate'
import { buildEngine, buildSearchDraft } from './searchDraft'

const valid = { title: ' 网页搜索 ', style: 'light', ...defaultSearchConfig() }

describe('搜索框卡草稿', () => {
  it('校验卡片名称，规则与链接卡一致', () => {
    expect(buildSearchDraft({ ...valid, title: '  ' })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, title: '是\u0007控制字符' })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, title: '好'.repeat(65) })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, title: '😀'.repeat(64) })).toHaveProperty('draft')
  })

  it('自定义名称、图标和地址随草稿独立保存，支持补全等号结尾的地址', () => {
    const custom = { name: '资料', url: 'https://docs.test/find?q=', icon: 'rgba:' + 'A'.repeat(5462) + '==' }
    const result = buildEngine(custom)
    if ('error' in result) throw Error(result.error)
    expect(result.engine.url).toBe(custom.url + '{query}')
    const input = { ...valid, defaultEngine: 2, engines: [...valid.engines, result.engine] }
    const saved = buildSearchDraft(input)
    if ('error' in saved) throw Error(saved.error)
    expect(saved.draft.config).toEqual({ engines: input.engines, defaultEngine: 2 })
    input.engines.pop()
    const edited = readSearchConfig(saved.draft.config)
    edited.engines[2]!.name = '改名'
    expect(readSearchConfig(saved.draft.config).engines[2]!.name).toBe('资料')
  })

  it('非法引擎、空列表、过量与无效默认索引不能保存', () => {
    for (const name of [' ', '字'.repeat(33)]) expect(buildEngine({ ...valid.engines[0]!, name })).toHaveProperty('error')
    for (const icon of ['rgba:QQ==', 'https://example.org/logo.png']) {
      expect(buildEngine({ ...valid.engines[0]!, icon })).toHaveProperty('error')
    }
    for (const defaultEngine of [-1, 2, 0.5]) expect(buildSearchDraft({ ...valid, defaultEngine })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, engines: [] })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, engines: Array(9).fill(valid.engines[0]) })).toHaveProperty('error')
  })
})
