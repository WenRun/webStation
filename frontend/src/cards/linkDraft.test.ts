import { describe, expect, it } from 'vitest'
import { buildLinkDraft } from './linkDraft'

const base = { title: ' 服务入口 ', style: 'dark', lanUrl: '', wanUrl: 'https://example.test/' }

describe('link card editor validation', () => {
  it('trims input, retains paths and omits cleared addresses', () => {
    expect(buildLinkDraft({ ...base, wanUrl: ' https://example.test/help?q=one%20two#docs ' })).toEqual({
      draft: { title: '服务入口', style: 'dark', config: { wanUrl: 'https://example.test/help?q=one%20two#docs' } },
    })
  })

  it('requires at least one valid address and checks both populated fields', () => {
    for (const lanUrl of ['javascript:void(0)', '//nas.test', 'http:///nas.test', 'http://@nas.test',
      'https://user:secret@example.test/', 'https://example.test:/', 'https://example.test/a b']) {
      expect(buildLinkDraft({ ...base, lanUrl })).toHaveProperty('error')
    }
    expect(buildLinkDraft({ ...base, wanUrl: '' })).toHaveProperty('error')
    expect(buildLinkDraft({ ...base, wanUrl: '', lanUrl: 'http://[::1]:8080/手册' })).toHaveProperty('draft')
  })

  it('counts title and URL length by code point rather than UTF-16 units', () => {
    const prefix = 'https://example.test/'
    const wanUrl = prefix + '😀'.repeat(2048 - prefix.length)
    expect(buildLinkDraft({ ...base, title: '😀'.repeat(64), wanUrl })).toHaveProperty('draft')
    expect(buildLinkDraft({ ...base, title: '😀'.repeat(65) })).toHaveProperty('error')
    expect(buildLinkDraft({ ...base, wanUrl: `${wanUrl}😀` })).toHaveProperty('error')
    expect(buildLinkDraft({ ...base, title: '   ' })).toHaveProperty('error')
  })
})
