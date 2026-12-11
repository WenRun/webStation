export interface PublicSite {
  name: string
  registrationAvailable: boolean
}

export interface SessionViewer {
  username: string
}

export interface AccountProfile extends SessionViewer {
  email: string | null
  phone: string | null
  avatarUrl: string | null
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
  constructor(readonly status: number, readonly requestId: string | null, readonly code?: string) {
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
  if (!response.ok) {
    let code: string | undefined
    try {
      if (response.headers.get('content-type')?.startsWith('application/json')) {
        const problem: { code?: unknown } | null = await response.json()
        if (typeof problem?.code === 'string') code = problem.code
      }
    } catch {
      // 反代或服务不可用时，状态码仍可用于选择安全的提示。
    }
    throw new ApiError(response.status, response.headers.get('x-request-id'), code)
  }
  return response
}

async function jsonBody<T>(response: Response): Promise<T> {
  // 反代配置错误时可能返回状态为 200 的 HTML，不把它当作 API 数据。
  if (!response.headers.get('content-type')?.startsWith('application/json')) {
    throw new ApiError(response.status, response.headers.get('x-request-id'))
  }
  return (await response.json()) as T
}

async function load<T>(path: string, signal?: AbortSignal): Promise<T> {
  // 请求同源 API；个人视图不能复用浏览器缓存的导航数据。
  return jsonBody<T>(await request(path, { signal }))
}

export const loadHome = (signal?: AbortSignal) => load<HomeView>('/api/home', signal)
export const loadPublicSite = (signal?: AbortSignal) => load<PublicSite>('/api/site/public', signal)
export const loadSession = (signal?: AbortSignal) => load<SessionViewer>('/api/me/session', signal)
export const loadProfile = (signal?: AbortSignal) => load<AccountProfile>('/api/me/profile', signal)

async function writeWithCsrf(path: string, method: 'POST' | 'PATCH', data: Record<string, string | null> | undefined,
                           signal?: AbortSignal, expectedUsername?: string) {
  // 令牌绑定当前服务器会话，不在登录、退出或换号后复用。
  const { token, viewer } = await load<{ token: string; viewer?: SessionViewer }>('/api/auth/csrf', signal)
  if (expectedUsername !== undefined && viewer?.username !== expectedUsername) {
    throw new ApiError(401, null, 'SESSION_CHANGED')
  }
  return request(path, {
    method,
    headers: data ? { 'X-CSRF-TOKEN': token, 'Content-Type': 'application/json' } : { 'X-CSRF-TOKEN': token },
    body: data ? JSON.stringify(data) : undefined,
    signal,
  })
}

function expectStatus(response: Response, status: number) {
  if (response.status !== status) throw new ApiError(response.status, response.headers.get('x-request-id'))
}

export const login = (username: string, password: string, signal?: AbortSignal) =>
  writeWithCsrf('/api/auth/login', 'POST', { username, password }, signal).then(response => expectStatus(response, 204))

export const register = (username: string, password: string, confirmPassword: string, signal?: AbortSignal) =>
  writeWithCsrf('/api/auth/register', 'POST', { username, password, confirmPassword }, signal)
    .then(response => expectStatus(response, 201))

export const logout = (signal?: AbortSignal) =>
  writeWithCsrf('/api/auth/logout', 'POST', undefined, signal).then(response => expectStatus(response, 204))

export const saveProfile = (username: string, email: string | null, phone: string | null, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/profile', 'PATCH', { email, phone }, signal, username).then(jsonBody<AccountProfile>)

export const changePassword = (username: string, currentPassword: string, newPassword: string, confirmPassword: string, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/password', 'POST', { currentPassword, newPassword, confirmPassword }, signal, username)
    .then(response => expectStatus(response, 204))
