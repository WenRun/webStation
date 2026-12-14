import { describe, expect, it } from 'vitest'
import { effectiveNetwork, isLanHostname, latencyText, latencyTier, preferenceKey, readNetworkPreference, rememberNetworkPreference } from './network'

describe('latency tier', () => {
  it('keeps the first hundred milliseconds green, three hundred yellow and everything above red', () => {
    expect(latencyTier(0)).toBe('good')
    expect(latencyTier(100)).toBe('good')
    expect(latencyTier(101)).toBe('fair')
    expect(latencyTier(300)).toBe('fair')
    expect(latencyTier(301)).toBe('poor')
    expect(latencyTier(2500)).toBe('poor')
    expect(latencyTier('failed')).toBe('poor')
  })

  it('shows the number with its unit and a dash when the probe failed', () => {
    expect(latencyText(12)).toBe('12ms')
    expect(latencyText(345)).toBe('345ms')
    expect(latencyText('failed')).toBe('—')
  })
})

describe('effective network', () => {
  it('treats private, loopback, link-local and overlay addresses and local names as the home network', () => {
    for (const host of ['192.168.1.10', '10.2.3.4', '172.16.0.9', '172.31.255.1', '127.0.0.1', 'localhost', 'NAS.local', 'nas.local.',
      'printer.localhost', '169.254.4.4', '100.64.0.1', '100.127.9.9', '[::1]', '[FE80::1]', '[fd00::1]', '[fc00::ab]',
      '[::ffff:192.168.1.5]', ' 192.168.1.10 ']) {
      expect(isLanHostname(host), host).toBe(true)
      expect(effectiveNetwork('auto', host), host).toBe('lan')
    }
  })

  it('treats public addresses, other hostnames and unusable values as outside', () => {
    for (const host of ['8.8.8.8', '172.15.255.255', '172.32.0.1', '192.169.0.1', '100.63.255.255', '100.128.0.1', '203.0.113.9',
      'nas.example.com', 'nas.example.com.', 'nas.local.evil.test', 'evillocalhost', 'localhost.evil.test', '[::ffff:8.8.8.8]',
      '[2001:db8::1]', '[fe7f::1]', '[fbff::1]', '', 'null', '192.168.1.256', '192.168.1.1:8080']) {
      expect(isLanHostname(host), host).toBe(false)
      expect(effectiveNetwork('auto', host), host).toBe('wan')
    }
  })

  it('lets the server-side view of the client network add to, but never replace, the address check', () => {
    expect(effectiveNetwork('auto', 'nas.example.com', 'lan')).toBe('lan')
    expect(effectiveNetwork('auto', 'nas.example.com', 'wan')).toBe('wan')
    expect(effectiveNetwork('auto', 'nas.example.com', 'unknown')).toBe('wan')
    expect(effectiveNetwork('auto', 'nas.example.com')).toBe('wan')
    expect(effectiveNetwork('auto', '192.168.1.10', 'wan')).toBe('lan')
  })

  it('honors manual choices even when they differ from auto', () => {
    expect(effectiveNetwork('lan', 'offsite.example', 'wan')).toBe('lan')
    expect(effectiveNetwork('wan', '192.168.1.10', 'lan')).toBe('wan')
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
