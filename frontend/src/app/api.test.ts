import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  ApiError, changeManagedAccountStatus, changePassword, createCard, deleteCard, loadAdminAudit, loadCard, loadCards,
  loadGuestLayout, publishGuestLayout, loadCardTemplates, loadHome, loadManagedAccounts, loadPersonalLayout, loadPing, loadProfile, saveCard, savePersonalLayout,
  loadPublicSite, loadSession, login, logout, register, revokeManagedAccountSessions, saveAdminSite, saveProfile, testMediaStorage, uploadAvatar,
  commitWorkspaceImport, downloadWorkspaceBackup, previewWorkspaceImport,
} from './api'

const json = (data: unknown, status = 200) => new Response(JSON.stringify({
  code: 'OK', message: '操作成功。', data, requestId: 'request-fixture', fieldErrors: [],
}), {
  status,
  headers: { 'content-type': 'application/json' },
})

describe('guest workspace', () => {
  it('uses the admin endpoint for both loading and publishing and sends the CSRF token', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ revision: 9 }))
      .mockResolvedValueOnce(json({ token: 'csrf', viewer: { username: 'Fixture' } }))
      .mockResolvedValueOnce(json({ revision: 10, newCardIds: {} }))
    vi.stubGlobal('fetch', fetchMock)
    const { revision } = await loadGuestLayout()
    const body = { baseRevision: revision, items: [], newCards: [], cardUpdates: [] }
    await publishGuestLayout('Fixture', body)
    expect(fetchMock).toHaveBeenNthCalledWith(1, '/api/admin/guest-layout', expect.objectContaining({ cache: 'no-store' }))
    expect(fetchMock).toHaveBeenNthCalledWith(3, '/api/admin/guest-layout', expect.objectContaining({
      method: 'PUT', body: JSON.stringify(body), headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'csrf' }),
    }))
  })
})

describe('workspace backups', () => {
  it('downloads an unwrapped attachment only for the expected viewer', async () => {
    const text = '{"format":"webstation-workspace"}'
    const attachment = (username: string) => new Response(text, { headers: {
      'content-type': 'application/json', 'content-disposition': 'attachment; filename="webstation-workspace.json"',
      'x-webstation-backup-owner': username,
    } })
    vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(attachment('Fixture')).mockResolvedValueOnce(attachment('Other')))
    expect(await (await downloadWorkspaceBackup('Fixture')).text()).toBe(text)
    await expect(downloadWorkspaceBackup('Fixture')).rejects.toMatchObject({ code: 'SESSION_CHANGED' })
  })

  it('sends raw bytes for preview and an explicit confirmation for the bound job', async () => {
    const file = new Blob(['{}'], { type: 'application/json' })
    const csrf = () => json({ token: 'token', viewer: { username: 'Fixture' } })
    const fetchMock = vi.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(json({ id: 'fixture-job' }, 201))
      .mockResolvedValueOnce(csrf()).mockResolvedValueOnce(json({ id: 'fixture-job', revision: 2 }))
    vi.stubGlobal('fetch', fetchMock)
    const preview = await previewWorkspaceImport('Fixture', file)
    expect(preview.id).toBe('fixture-job')
    expect(await commitWorkspaceImport('Fixture', preview.id)).toMatchObject({ revision: 2 })
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/imports/preview', expect.objectContaining({
      method: 'POST', body: file, headers: expect.objectContaining({ 'Content-Type': 'application/octet-stream', 'X-CSRF-TOKEN': 'token' }),
    }))
    expect(fetchMock).toHaveBeenNthCalledWith(4, '/api/me/imports/fixture-job/commit', expect.objectContaining({
      method: 'POST', body: JSON.stringify({ confirm: true }),
    }))
  })
})

describe('avatar requests', () => {
  it('stages raw file bytes with CSRF before any profile mutation', async () => {
    const file = new Blob([new Uint8Array([137, 80, 78, 71])], { type: 'image/png' })
    const resource = { id: 'fixture-id', url: '/api/assets/fixture-id', width: 16, height: 16 }
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'token', viewer: { username: 'Fixture' } }))
      .mockResolvedValueOnce(json(resource, 201))
    vi.stubGlobal('fetch', fetchMock)
    expect(await uploadAvatar('Fixture', file)).toEqual(resource)
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/uploads?purpose=avatar', expect.objectContaining({
      method: 'POST', body: file, credentials: 'same-origin',
      headers: expect.objectContaining({ 'Content-Type': 'application/octet-stream', 'X-CSRF-TOKEN': 'token' }),
    }))
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('only removes an avatar when the save explicitly sends null and refuses stale owners', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'token', viewer: { username: 'Fixture' } }))
      .mockResolvedValueOnce(json({ username: 'Fixture', avatarUrl: null }))
      .mockResolvedValueOnce(json({ token: 'token', viewer: { username: 'Other' } }))
    vi.stubGlobal('fetch', fetchMock)
    await saveProfile('Fixture', { avatarAssetId: null })
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/profile', expect.objectContaining({
      method: 'PATCH', body: JSON.stringify({ avatarAssetId: null }),
    }))
    await expect(uploadAvatar('Fixture', new Blob(['fixture']))).rejects.toMatchObject({ code: 'SESSION_CHANGED' })
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })
})

describe('latency probe', () => {
  it('measures the round trip with an empty probe that carries no data', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json(null))
    vi.stubGlobal('fetch', fetchMock)
    expect(await loadPing()).toBeNull()
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('/api/ping', expect.objectContaining({ cache: 'no-store' }))
  })
})

describe('layout requests', () => {
  it('loads the personal workspace snapshot without a client-chosen workspace', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ revision: 12, layout: { columns: 24, items: [] } }))
    vi.stubGlobal('fetch', fetchMock)
    expect((await loadPersonalLayout()).revision).toBe(12)
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('/api/me/layout', expect.objectContaining({ cache: 'no-store' }))
  })

  it('sends copy-on-save through one CSRF-guarded PUT and resolves temporary IDs', async () => {
    const payload = { baseRevision: 4, items: [{ clientId: 'tmp-1', x: 1, y: 2, w: 6, h: 1 }],
      newCards: [{ clientId: 'tmp-1', type: 'link', title: 'A', style: 'light', config: { wanUrl: 'https://example.test/' } }],
      cardUpdates: [] }
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'fixture-token', viewer: { username: 'Fixture' } }))
      .mockResolvedValueOnce(json({ revision: 5, newCardIds: { 'tmp-1': 'real-id' } }))
    vi.stubGlobal('fetch', fetchMock)
    expect(await savePersonalLayout('Fixture', payload)).toEqual({ revision: 5, newCardIds: { 'tmp-1': 'real-id' } })
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/layout', expect.objectContaining({
      method: 'PUT', body: JSON.stringify(payload), headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'fixture-token' }),
    }))
  })

  it('does not use a personal request for an explicit public homepage', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ view: 'public', cards: [] }))
    vi.stubGlobal('fetch', fetchMock)
    expect((await loadHome(undefined, true)).view).toBe('public')
    expect(fetchMock).toHaveBeenCalledExactlyOnceWith('/api/home?view=public', expect.objectContaining({ cache: 'no-store' }))
  })
})

describe('personal card requests', () => {
  const draft = { title: '链接示例', style: 'dark', config: { wanUrl: 'https://example.test/' } }

  it('loads a filtered private page and a card detail separately', async () => {
    const page = { items: [], page: 2, size: 25, hasMore: true, revision: 12, viewer: { username: 'Fixture' } }
    const detail = { revision: 12, card: { ...draft, id: 'fixture-id', type: 'link', configVersion: 1, isPublic: false } }
    const fetchMock = vi.fn().mockResolvedValueOnce(json([{ type: 'link' }]))
      .mockResolvedValueOnce(json(page)).mockResolvedValueOnce(json(detail))
    vi.stubGlobal('fetch', fetchMock)
    expect(await loadCardTemplates()).toEqual([{ type: 'link' }])
    expect(await loadCards('label_%', 'link', 2)).toEqual(page)
    expect(await loadCard('fixture-id')).toEqual(detail)
    expect(fetchMock).toHaveBeenNthCalledWith(1, '/api/me/plugins', expect.objectContaining({ cache: 'no-store' }))
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/cards?q=label_%25&type=link&page=2', expect.objectContaining({ cache: 'no-store' }))
    expect(fetchMock).toHaveBeenNthCalledWith(3, '/api/me/cards/fixture-id', expect.objectContaining({ cache: 'no-store' }))
  })

  it('uses the original revision and current CSRF token for creation and deletion', async () => {
    const token = () => json({ token: 'fixture-token', viewer: { username: 'Fixture' } })
    const fetchMock = vi.fn().mockResolvedValueOnce(token()).mockResolvedValueOnce(json({ revision: 13 }, 201))
      .mockResolvedValueOnce(token()).mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    expect((await createCard('Fixture', 'link', 12, draft)).revision).toBe(13)
    await deleteCard('Fixture', 'fixture-id', 13)
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/cards', expect.objectContaining({
      method: 'POST', body: JSON.stringify({ ...draft, type: 'link', baseRevision: 12 }),
      headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'fixture-token' }),
    }))
    expect(fetchMock).toHaveBeenNthCalledWith(4, '/api/me/cards/fixture-id?baseRevision=13', expect.objectContaining({
      method: 'DELETE', body: undefined, headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'fixture-token' }),
    }))
  })

  it('surfaces a revision conflict and does not retry the write', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'fixture-token', viewer: { username: 'Fixture' } }))
      .mockResolvedValueOnce(new Response('{"code":"REVISION_CONFLICT","requestId":"conflict-fixture"}', {
        status: 409, headers: { 'content-type': 'application/json' },
      }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(saveCard('Fixture', 'fixture-id', 12, draft)).rejects.toMatchObject({ status: 409, code: 'REVISION_CONFLICT' })
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/me/cards/fixture-id', expect.objectContaining({
      method: 'PATCH', body: JSON.stringify({ ...draft, baseRevision: 12 }),
    }))
  })

  it('never sends the card draft after the current session changes identity', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'other-token', viewer: { username: 'Other' } }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(createCard('Fixture', 'link', 0, draft)).rejects.toMatchObject({ status: 401, code: 'SESSION_CHANGED' })
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})

describe('site administration requests', () => {
  it('loads only one page at a time from the private account and audit endpoints', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ items: [], page: 2, size: 20, hasMore: true }))
      .mockResolvedValueOnce(json({ items: [], page: 3, size: 20, hasMore: false }))
    vi.stubGlobal('fetch', fetchMock)
    expect((await loadManagedAccounts('filter_name', 2)).hasMore).toBe(true)
    expect((await loadAdminAudit(3)).page).toBe(3)
    expect(fetchMock).toHaveBeenNthCalledWith(1, '/api/admin/users?q=filter_name&page=2', expect.objectContaining({ cache: 'no-store' }))
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/admin/audit?page=3', expect.objectContaining({ cache: 'no-store' }))
  })

  it('submits settings with the active administrator’s CSRF token', async () => {
    const settings = { registrationOpen: false }
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'admin-token', viewer: { username: 'FixtureAdmin' } }))
      .mockResolvedValueOnce(json(settings))
    vi.stubGlobal('fetch', fetchMock)
    expect(await saveAdminSite('FixtureAdmin', settings)).toEqual(settings)
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/admin/site', expect.objectContaining({
      method: 'PATCH', body: JSON.stringify(settings), headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'admin-token' }),
    }))
  })

  it('sends image host drafts without the masked xxxSet markers and probes as a separate command', async () => {
    const draft = {
      backend: 'webdav' as const,
      webdav: { baseUrl: 'https://dav.example.com/media/', username: 'dav', password: '' },
    }
    const saved = { registrationOpen: true, mediaStorage: { ...draft, webdav: { ...draft.webdav, passwordSet: true } } }
    const probe = { ok: false, failedStage: 'put' }
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'admin-token', viewer: { username: 'FixtureAdmin' } }))
      .mockResolvedValueOnce(json(saved))
      .mockResolvedValueOnce(json({ token: 'admin-token', viewer: { username: 'FixtureAdmin' } }))
      .mockResolvedValueOnce(json(probe))
    vi.stubGlobal('fetch', fetchMock)
    expect(await saveAdminSite('FixtureAdmin', { mediaStorage: draft })).toEqual(saved)
    expect(JSON.parse(fetchMock.mock.calls[1][1].body)).toEqual({ mediaStorage: draft })
    expect(await testMediaStorage('FixtureAdmin', draft)).toEqual(probe)
    expect(fetchMock.mock.calls[3][0]).toBe('/api/admin/media-storage/test')
    expect(JSON.parse(fetchMock.mock.calls[3][1].body)).toEqual({ mediaStorage: draft })
  })

  it('keeps account status and session revocation as separate commands', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(json({ token: 'first-token', viewer: { username: 'FixtureAdmin' } }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
      .mockResolvedValueOnce(json({ token: 'second-token', viewer: { username: 'FixtureAdmin' } }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    vi.stubGlobal('fetch', fetchMock)
    await changeManagedAccountStatus('FixtureAdmin', 'test-id', 'DISABLED')
    await revokeManagedAccountSessions('FixtureAdmin', 'test-id')
    expect(fetchMock).toHaveBeenNthCalledWith(2, '/api/admin/users/test-id/status', expect.objectContaining({
      method: 'PUT', body: JSON.stringify({ status: 'DISABLED' }), headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'first-token' }),
    }))
    expect(fetchMock).toHaveBeenNthCalledWith(4, '/api/admin/users/test-id/revoke-sessions', expect.objectContaining({
      method: 'POST', headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'second-token' }),
    }))
  })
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
      .mockResolvedValueOnce(json(null, 201))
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
    expect(await saveProfile('Fixture', { email: null, phone: '' })).toEqual(profile)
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
      .mockResolvedValueOnce(new Response('{"code":"REGISTRATION_CLOSED","data":null,"requestId":"registration-fixture","fieldErrors":[]}', {
        status: 403, headers: { 'content-type': 'application/json' },
      }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(register('Fixture', 'fixture test password', 'fixture test password'))
      .rejects.toMatchObject({ status: 403, code: 'REGISTRATION_CLOSED', requestId: 'registration-fixture' })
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

  it('rejects json without the unified success envelope', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{"view":"public"}', {
      headers: { 'content-type': 'application/json' },
    })))
    await expect(loadHome()).rejects.toMatchObject({ status: 200 })
  })

  it('returns a typed error for malformed JSON instead of a parsing exception', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{', {
      headers: { 'content-type': 'application/json', 'x-request-id': 'invalid-json-fixture' },
    })))
    await expect(loadHome()).rejects.toMatchObject({ status: 200, requestId: 'invalid-json-fixture' })
  })
})
