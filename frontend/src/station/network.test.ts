import { describe, expect, it } from 'vitest'
import { effectiveNetwork, preferenceKey, readNetworkPreference, rememberNetworkPreference } from './network'

describe('effective network', () => {
  const lan = ['https://nas.home.test:8443', 'http://[::1]']

  it('uses the complete browser origin in auto mode', () => {
    expect(effectiveNetwork('auto', 'https://nas.home.test:8443', lan)).toBe('lan')
    expect(effectiveNetwork('auto', 'http://[::1]', lan)).toBe('lan')
    for (const unlisted of ['http://nas.home.test:8443', 'https://nas.home.test', 'https://nas.home.test:8433',
      'https://nas.home.test.evil.test:8443', 'https://nas.home.test:8443/a', 'https://other.home.test:8443', 'null']) {
      expect(effectiveNetwork('auto', unlisted, lan)).toBe('wan')
    }
    expect(effectiveNetwork('auto', 'http://127.0.0.1:8080', [])).toBe('wan')
  })

  it('honors manual choices even when they differ from auto', () => {
    expect(effectiveNetwork('lan', 'https://offsite.test', lan)).toBe('lan')
    expect(effectiveNetwork('wan', lan[0]!, lan)).toBe('wan')
  })
})

describe('local network preference', () => {
  it('stores only a mode for the active account and restores it case-insensitively', () => {
    const values = new Map<string, string>()
    const store = () => ({ getItem: (key: string) => values.get(key) ?? null, setItem: (key: string, value: string) => { values.set(key, value) } })
    expect(readNetworkPreference('Alice', store)).toBe('auto')
    rememberNetworkPreference('Alice', 'lan', store)
    expect([...values.values()]).toEqual(['lan'])
    expect(readNetworkPreference('ALICE', store)).toBe('lan')
    expect(readNetworkPreference('Bob', store)).toBe('auto')
    rememberNetworkPreference('Bob', 'wan', store)
    expect(readNetworkPreference('Alice', store)).toBe('lan')
    expect(readNetworkPreference('Bob', store)).toBe('wan')
    values.set(preferenceKey('Bob'), 'https://example.test/')
    expect(readNetworkPreference('Bob', store)).toBe('auto')
    rememberNetworkPreference('Alice', 'auto', store)
    expect(readNetworkPreference('Alice', store)).toBe('auto')
  })

  it('does not depend on access to browser storage', () => {
    const unavailable = () => { throw new Error('storage disabled') }
    expect(readNetworkPreference('Account', unavailable)).toBe('auto')
    expect(() => rememberNetworkPreference('Account', 'lan', unavailable)).not.toThrow()
  })
})
