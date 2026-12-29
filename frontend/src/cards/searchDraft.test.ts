import { describe, expect, it } from 'vitest'
import { buildSearchDraft } from './searchDraft'

const valid = { title: ' 网页搜索 ', style: 'light', engine: 'google' }

describe('搜索框卡草稿', () => {
  it('校验卡片名称，规则与链接卡一致', () => {
    expect(buildSearchDraft({ ...valid, title: '  ' })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, title: '是\u0007控制字符' })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, title: '好'.repeat(65) })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, title: '😀'.repeat(64) })).toHaveProperty('draft')
  })

  it('配置只携带所选引擎，非法引擎整体拒绝', () => {
    expect(buildSearchDraft(valid)).toEqual({
      draft: { title: '网页搜索', style: 'light', config: { engine: 'google' } },
    })
    expect(buildSearchDraft({ ...valid, engine: 'baidu' })).toEqual({
      draft: { title: '网页搜索', style: 'light', config: { engine: 'baidu' } },
    })
    expect(buildSearchDraft({ ...valid, engine: '360' })).toHaveProperty('error')
    expect(buildSearchDraft({ ...valid, engine: '' })).toHaveProperty('error')
  })
})
