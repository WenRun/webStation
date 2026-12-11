export interface PublicSite {
  name: string
  registrationAvailable: boolean
}

export interface PublicHome {
  view: 'public'
  appearance: {
    name: string
    logoUrl: string | null
    filings: { label: string; url: string | null }[]
    background: { mode: 'builtin'; images: [] }
  }
  network: { mode: 'wan' }
  layout: { columns: 24; items: { cardId: string; x: number; y: number; w: number; h: number }[] }
  cards: { id: string; type: string; title: string; style: string; config: Record<string, unknown> }[]
}

export class ApiError extends Error {
  constructor(readonly status: number, readonly requestId: string | null) {
    super('无法读取站点数据')
    this.name = 'ApiError'
  }
}

async function load<T>(path: string, signal?: AbortSignal): Promise<T> {
  // 请求同源 API；个人视图上线后也不能复用浏览器缓存的导航数据。
  const response = await fetch(path, {
    headers: { Accept: 'application/json' },
    cache: 'no-store',
    signal,
  })
  // 反代配置错误时可能返回状态为 200 的 HTML，不把它当作 API 数据。
  if (!response.ok || !response.headers.get('content-type')?.startsWith('application/json')) {
    throw new ApiError(response.status, response.headers.get('x-request-id'))
  }
  return (await response.json()) as T
}

export const loadHome = (signal?: AbortSignal) => load<PublicHome>('/api/home', signal)
export const loadPublicSite = (signal?: AbortSignal) => load<PublicSite>('/api/site/public', signal)
