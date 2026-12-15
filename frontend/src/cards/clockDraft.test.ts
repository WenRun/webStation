import { describe, expect, it } from 'vitest'
import { buildClockDraft } from './clockDraft'

const valid = { title: ' 书房时钟 ', style: 'digital', format: '24', cities: ['los-angeles'] }

describe('时钟卡草稿', () => {
  it('校验卡片名称，规则与链接卡一致', () => {
    expect(buildClockDraft({ ...valid, title: '  ' })).toHaveProperty('error')
    expect(buildClockDraft({ ...valid, title: '是\u0007控制字符' })).toHaveProperty('error')
    expect(buildClockDraft({ ...valid, title: '好'.repeat(65) })).toHaveProperty('error')
    expect(buildClockDraft({ ...valid, title: '😀'.repeat(64) })).toHaveProperty('draft')
    expect(buildClockDraft(valid)).toEqual({
      draft: { title: '书房时钟', style: 'digital', config: { format: '24' } },
    })
  })

  it('数字类样式提交 12/24 小时制，其他样式不携带该设置', () => {
    expect(buildClockDraft({ ...valid, style: 'digital', format: '12' })).toEqual({
      draft: { title: '书房时钟', style: 'digital', config: { format: '12' } },
    })
    expect(buildClockDraft({ ...valid, style: 'flip', format: '24' })).toEqual({
      draft: { title: '书房时钟', style: 'flip', config: { format: '24' } },
    })
    expect(buildClockDraft({ ...valid, style: 'calendar' })).toEqual({
      draft: { title: '书房时钟', style: 'calendar', config: { format: '24' } },
    })
    expect(buildClockDraft({ ...valid, style: 'aurora', format: '18' })).toHaveProperty('error')
    expect(buildClockDraft({ ...valid, style: 'analog', format: '18' })).toEqual({
      draft: { title: '书房时钟', style: 'analog', config: {} },
    })
  })

  it('世界时钟去重并过滤未知城市，数量须为 1–3 个', () => {
    expect(buildClockDraft({ ...valid, style: 'world', cities: ['tokyo', 'tokyo', 'berlin', 'london'] })).toEqual({
      draft: { title: '书房时钟', style: 'world', config: { cities: ['tokyo', 'london'] } },
    })
    expect(buildClockDraft({ ...valid, style: 'world', cities: [] })).toHaveProperty('error')
    expect(buildClockDraft({ ...valid, style: 'world', cities: ['a', 'b', 'c', 'd', 'e'] })).toHaveProperty('error')
    // 世界时钟不携带小时制设置，即使表单里残留了之前的值。
    expect(buildClockDraft({ ...valid, style: 'world', cities: ['sydney'] })).toEqual({
      draft: { title: '书房时钟', style: 'world', config: { cities: ['sydney'] } },
    })
  })
})
