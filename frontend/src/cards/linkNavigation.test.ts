import { describe, expect, it } from 'vitest'
import { addressOptions, linkAddresses, missingAddressMessage, safeHttpLink } from './linkNavigation'

const lan = 'http://[::1]:8081/path?q=%E7%B6%B2#section'
const wan = 'https://docs.example.test/帮助?q=1#guide'

describe('link card addresses', () => {
  it('accepts absolute HTTP(S) addresses with ports, paths, queries and fragments', () => {
    expect(safeHttpLink(lan)).toBe(lan)
    expect(safeHttpLink(wan)).toBe(wan)
    expect(safeHttpLink('HTTP://nas.test/')).toBe('HTTP://nas.test/')
  })

  it('excludes unsafe or malformed targets before rendering hrefs', () => {
    for (const input of [null, 3, [], {}, '', '/local', '//untrusted.test', 'https:/untrusted.test', 'https:///untrusted.test',
      'javascript:alert(1)', 'data:text/html,text', 'file:///tmp/a', ' https://bad.test', 'https://bad.test/a\nb',
      'https://@bad.test', 'https://user:secret@bad.test', 'http://test\\other.test', 'http://test:99999',
      'https://bad.test:/a', 'https://bad.test/%ZZ', 'https://bad.test/' + 'a'.repeat(2050)]) {
      expect(safeHttpLink(input)).toBeUndefined()
    }
  })

  it('keeps unavailable modes empty and exposes other addresses only as explicit choices', () => {
    const onlyLan = linkAddresses({ lanUrl: lan }, true)
    expect(onlyLan.wan).toBeUndefined()
    expect(addressOptions(onlyLan)).toEqual([{ mode: 'lan', url: lan }])
    expect(missingAddressMessage('wan', addressOptions(onlyLan))).toContain('仅配置内网地址')
    const onlyWan = linkAddresses({ wanUrl: wan }, true)
    expect(onlyWan.lan).toBeUndefined()
    expect(missingAddressMessage('lan', addressOptions(onlyWan))).toContain('未配置内网地址')
    expect(missingAddressMessage('lan', [])).toContain('没有可用的地址')
    expect(addressOptions(linkAddresses({ lanUrl: lan, wanUrl: wan }, true))).toEqual([{ mode: 'lan', url: lan }, { mode: 'wan', url: wan }])
  })

  it('never constructs an internal action for guests even if a caller passes internal data', () => {
    const guest = linkAddresses({ lanUrl: lan, wanUrl: wan }, false)
    expect(guest.lan).toBeUndefined()
    expect(addressOptions(guest)).toEqual([{ mode: 'wan', url: wan }])
    expect(addressOptions(linkAddresses({ lanUrl: lan }, false))).toEqual([])
  })
})
