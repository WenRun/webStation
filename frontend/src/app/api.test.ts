import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, loadHome, loadPublicSite } from './api'

const json = (body: unknown) => new Response(JSON.stringify(body), {
  headers: { 'content-type': 'application/json' },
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
