export interface PublicSite {
  name: string
  registrationAvailable: boolean
}

export interface SessionViewer {
  username: string
}

interface HomePayload {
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

export type HomeView = HomePayload & (
  { view: 'public'; viewer?: never } | { view: 'personal'; viewer: SessionViewer }
)

export class ApiError extends Error {
  constructor(readonly status: number, readonly requestId: string | null) {
    super('无法读取站点数据')
    this.name = 'ApiError'
  }
}

async function request(path: string, init?: RequestInit): Promise<Response> {
  const response = await fetch(path, {
    ...init,
    headers: { Accept: 'application/json', ...init?.headers },
    cache: 'no-store',
    credentials: 'same-origin',
  })
  if (!response.ok) throw new ApiError(response.status, response.headers.get('x-request-id'))
  return response
}

async function load<T>(path: string, signal?: AbortSignal): Promise<T> {
  // 请求同源 API；个人视图不能复用浏览器缓存的导航数据。
  const response = await request(path, { signal })
  // 反代配置错误时可能返回状态为 200 的 HTML，不把它当作 API 数据。
  if (!response.headers.get('content-type')?.startsWith('application/json')) {
    throw new ApiError(response.status, response.headers.get('x-request-id'))
  }
  return (await response.json()) as T
}

export const loadHome = (signal?: AbortSignal) => load<HomeView>('/api/home', signal)
export const loadPublicSite = (signal?: AbortSignal) => load<PublicSite>('/api/site/public', signal)
export const loadSession = (signal?: AbortSignal) => load<SessionViewer>('/api/me/session', signal)

async function postWithCsrf(path: string, data: { username: string; password: string } | undefined, signal?: AbortSignal) {
  // 令牌绑定当前服务器会话，不在登录、退出或换号后复用。
  const { token } = await load<{ token: string }>('/api/auth/csrf', signal)
  const response = await request(path, {
    method: 'POST',
    headers: data ? { 'X-CSRF-TOKEN': token, 'Content-Type': 'application/json' } : { 'X-CSRF-TOKEN': token },
    body: data ? JSON.stringify(data) : undefined,
    signal,
  })
  if (response.status !== 204) throw new ApiError(response.status, response.headers.get('x-request-id'))
}

export const login = (username: string, password: string, signal?: AbortSignal) =>
  postWithCsrf('/api/auth/login', { username, password }, signal)

export const logout = (signal?: AbortSignal) => postWithCsrf('/api/auth/logout', undefined, signal)
