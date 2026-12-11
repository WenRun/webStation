import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, changePassword, loadHome, loadProfile, loadPublicSite, loadSession, login, logout, register, saveProfile } from './api'

const json = (body: unknown) => new Response(JSON.stringify(body), {
  headers: { 'content-type': 'application/json' },
})

describe('session requests', () => {
  it('fetches a token before login and sends the original password only in a POST body', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'login-csrf' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    const signal = new AbortController().signal
    await login('StationOwner', ' password with spaces ', signal)

    expect(fetchMock).toHaveBeenNthCalledWith(1, '/api/auth/csrf', expect.objectContaining({ signal }))
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/auth/login', expect.objectContaining({
      method: 'POST', signal, cache: 'no-store', credentials: 'same-origin',
      body: JSON.stringify({ username: 'StationOwner', password: ' password with spaces ' }),
      headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'login-csrf' }),
    }))
  })

  it('does not reuse the login token for logout', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'before-login' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(json({ token: 'after-login' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    await login('StationOwner', 'a disposable test password')
    await logout()

    expect(fetchMock).toHaveBeenNthCalledWith(3, '/api/auth/csrf', expect.anything())
    expect(fetchMock).toHaveBeenNthCalledWith(4, '/api/auth/logout', expect.objectContaining({
      method: 'POST', headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'after-login' }),
    }))
  })

  it('treats an expired protected session as unauthorized', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 401 }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(loadSession()).rejects.toMatchObject({ status: 401 })
  })

  it('does not treat an HTML success response as a completed login', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'csrf' }))
      .mockResolvedValueOnce(new Response('<!doctype html>', { headers: { 'content-type': 'text/html' } }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(login('StationOwner', 'a disposable test password')).rejects.toBeInstanceOf(ApiError)
  })
})

describe('registration and private account settings', () => {
  it('sends only username and both password fields when registering', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'signup-token' }))
      .mockResolvedValueOnce(new Response(null, { status: 201 }))
    vi.stubGlobal('fetch', fetchMock)
    const password = '  test account password  '
    await register('Fixture', password, password)

    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/auth/register', expect.objectContaining({
      method: 'POST', body: JSON.stringify({ username: 'Fixture', password, confirmPassword: password }),
      headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'signup-token' }),
    }))
  })

  it('reads the current profile without carrying any client-selected account ID', async () => {
    const profile = { username: 'Fixture', email: null, phone: null, avatarUrl: null }
    const fetchMock = vi.fn().mockResolvedValueOnce(json(profile))
    vi.stubGlobal('fetch', fetchMock)
    expect(await loadProfile()).toEqual(profile)
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('/api/me/profile', expect.objectContaining({ cache: 'no-store' }))
  })

  it('sends contact clears in a PATCH paired to the current authenticated viewer', async () => {
    const profile = { username: 'Fixture', email: null, phone: '', avatarUrl: null }
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'profile-token', viewer: { username: 'Fixture' } }))
      .mockResolvedValueOnce(json(profile))
    vi.stubGlobal('fetch', fetchMock)
    expect(await saveProfile('Fixture', null, '')).toEqual(profile)
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/profile', expect.objectContaining({
      method: 'PATCH', body: JSON.stringify({ email: null, phone: '' }),
      headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'profile-token' }),
    }))
  })

  it('does not send stale private input after switching accounts in another tab', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'other-token', viewer: { username: 'Other' } }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(changePassword('Fixture', 'old fixture password', 'new fixture password', 'new fixture password'))
      .rejects.toMatchObject({ status: 401, code: 'SESSION_CHANGED' })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('uses only the API error code to distinguish a closed registration', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'signup-token' }))
      .mockResolvedValueOnce(new Response('{"code":"REGISTRATION_CLOSED"}', {
        status: 403, headers: { 'content-type': 'application/json' },
      }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(register('Fixture', 'fixture test password', 'fixture test password'))
      .rejects.toMatchObject({ status: 403, code: 'REGISTRATION_CLOSED' })
  })
})

afterEach(() => vi.unstubAllGlobals())

describe('public navigation requests', () => {
  it('loads the home payload in a single same-origin, uncached request', async () => {
    const payload = {
      view: 'public',
      appearance: { name: 'webStation', logoUrl: null, filings: [], background: { mode: 'builtin', images: [] } },
      network: { mode: 'wan' },
      layout: { columns: 24, items: [] },
      cards: [],
    }
    const fetchMock = vi.fn().mockResolvedValue(json(payload))
    vi.stubGlobal('fetch', fetchMock)
    const signal = new AbortController().signal

    expect(await loadHome(signal)).toEqual(payload)
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('/api/home', expect.objectContaining({ cache: 'no-store', signal }))
  })

  it('loads public site metadata without calling the homepage API', async () => {
    const fetchMock = vi.fn().mockResolvedValue(json({ name: 'webStation', registrationAvailable: false }))
    vi.stubGlobal('fetch', fetchMock)
    expect(await loadPublicSite()).toEqual({ name: 'webStation', registrationAvailable: false })
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('/api/site/public', expect.anything())
  })

  it('surfaces an unavailable API with its request ID', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', {
      status: 503, headers: { 'x-request-id': 'request-1' },
    })))
    await expect(loadHome()).rejects.toMatchObject({ status: 503, requestId: 'request-1' })
  })

  it('does not parse a misconfigured proxy’s HTML as a successful API response', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('<!doctype html>', {
      headers: { 'content-type': 'text/html' },
    })))
    await expect(loadHome()).rejects.toBeInstanceOf(ApiError)
  })
})
