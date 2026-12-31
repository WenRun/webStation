export interface PublicSite {
  name: string
  registrationAvailable: boolean
  logoUrl?: string | null
}

export interface SessionViewer {
  username: string
  avatarUrl?: string | null
  siteName?: string | null
  siteLogoUrl?: string | null
}

export interface SessionDetails extends SessionViewer {
  canManageSite: boolean
}

export interface AccountProfile extends SessionViewer {
  email: string | null
  phone: string | null
  avatarUrl: string | null
}

export interface ProfileChanges {
  email?: string | null
  phone?: string | null
  avatarAssetId?: string | null
}

export interface UploadedImage { id: string; url: string; width: number; height: number }

/** 服务端看到的访客网络，只交给本人选择内外网地址；部署者没有开启可信反向代理时为 unknown。 */
export type ClientNetwork = 'lan' | 'wan' | 'unknown'

export interface SiteManagement {
  registrationOpen: boolean
  mediaStorage: MediaStorageView
}

/**
 * 图床配置的服务端视图：密钥只回显 xxxSet 布尔值，明文永不下发。
 * 图片仍由本站 /api/assets/** 代理展示，不直接暴露图床地址。
 */
export interface MediaStorageView {
  backend: 'none' | 's3' | 'webdav' | 'imagehost'
  s3?: { endpoint: string; region: string; bucket: string; accessKey: string; pathStyle: boolean; secretKeySet: boolean }
  webdav?: { baseUrl: string; username: string; passwordSet: boolean }
  imagehost?: { uploadUrl: string; fileField: string; tokenHeader: string; urlField: string; tokenSet: boolean }
}

/** 提交给服务端的图床配置（不含 xxxSet 标记）：密钥字段为空串表示沿用已存值。 */
export interface MediaStorageDraft {
  backend: MediaStorageView['backend']
  s3?: { endpoint: string; region: string; bucket: string; accessKey: string; secretKey: string; pathStyle: boolean }
  webdav?: { baseUrl: string; username: string; password: string }
  imagehost?: { uploadUrl: string; fileField: string; tokenHeader: string; token: string; urlField: string }
}

export type SiteSettingsChanges = { registrationOpen?: boolean; mediaStorage?: MediaStorageDraft }

export interface MediaStorageProbeResult { ok: boolean; failedStage: string | null }

export type AccountStatus = 'ACTIVE' | 'DISABLED'

export interface ManagedAccount {
  id: string
  username: string
  role: 'ADMIN' | 'MEMBER'
  status: AccountStatus
  createdAt: string
}

export interface AdminAuditItem {
  id: string
  actorUsername: string
  action: string
  targetUsername: string | null
  targetPluginType?: string | null
  outcome: 'SUCCESS' | 'FAILED'
  resultCode: string
  requestId: string
  createdAt: string
}

export interface ResultPage<T> {
  items: T[]
  page: number
  size: number
  hasMore: boolean
}

export interface CardTemplate {
  templateId?: string
  category?: string
  sortOrder?: number
  recommended?: boolean
  defaultConfig?: Record<string, unknown> | null
  defaultAppearance?: CardAppearance | null
  type: string
  releaseVersion: string
  configVersion: number
  name: string
  description: string
  icon: string
  styles: { id: string; label: string; defaultSize?: GridSize; minSize?: GridSize; disabled?: boolean }[]
  defaultStyle: string
  defaultSize: { w: number; h: number }
  minSize: { w: number; h: number }
}

type GridSize = Pick<GridRect, 'w' | 'h'>
export type CatalogTemplate = CardTemplate & { templateId: string; category: string; sortOrder: number; recommended: boolean }
export interface PluginCatalogEntry { template: CatalogTemplate; listed: boolean; revision: number }
export interface PluginDefaultsPatch {
  sortOrder?: number; recommended?: boolean
  defaultConfig?: Record<string, unknown> | null; defaultAppearance?: CardAppearance | null
  name?: string | null; description?: string | null; defaultStyle?: string | null
  defaultWidth?: number | null; defaultHeight?: number | null
}

export interface CardDraft {
  title: string
  style: string
  config: Record<string, unknown>
  isPublic?: boolean
  appearance?: CardAppearance
}

/** 卡片实例外观。访客页只读取独立访客工作区的样式。 */
export type CardAppearance = import('../cards/appearance').CardAppearance

/** 本人卡片摘要；lanUrl、wanUrl 只出现在本人的列表里，供数据管理页展示，未配置时为 null。 */
export interface CardSummary {
  id: string
  type: string
  title: string
  style: string
  placed: boolean
  isPublic: boolean
  lanUrl?: string | null
  wanUrl?: string | null
}

/** 全工作区的卡片数与已放置数，不受列表的类型、名称筛选影响。 */
export interface CardCounts { total: number; placed: number }

export type CardPage = ResultPage<CardSummary> & { viewer: SessionViewer; canPublish: boolean; revision: number; counts?: CardCounts; installed?: CardTemplate[] }
export type StationCardData = Omit<CardDraft, 'isPublic'> & { id: string; type: string }
export type SavedCard = StationCardData & { configVersion: number; isPublic: boolean }

export interface CardSnapshot {
  revision: number
  card: SavedCard
}

export interface GridRect { x: number; y: number; w: number; h: number }
export type GridPosition = GridRect & { cardId: string }
export type StationLayout = { columns: 24; items: GridPosition[] }

export interface PersonalLayout {
  viewer: SessionViewer
  canPublish: boolean
  siteName: string
  appearance?: StationAppearance
  clientNetwork: ClientNetwork
  revision: number
  maxRows: number
  layout: StationLayout
  cards: SavedCard[]
  installed?: CardTemplate[]
}

export interface LayoutSave {
  baseRevision: number
  items: (GridRect & ({ cardId: string } | { clientId: string }))[]
  newCards: (CardDraft & { clientId: string; type: string })[]
  cardUpdates: (Partial<CardDraft> & { cardId: string })[]
}

export interface LayoutSaved {
  revision: number
  newCardIds: Record<string, string>
}

export type BackgroundMode = 'random' | 'rotation' | 'fixed'
export interface Filing { label: string; url: string | null }
export interface AppearanceVisibility { name: boolean | null; logo: boolean | null; filings: boolean | null }
export interface StationBackground {
  mode: BackgroundMode | 'builtin'
  images: { id: string; url: string; mobileUrl: string }[]
  intervalSeconds: number
  fixedAssetId: string | null
}
export interface StationAppearance {
  name: string
  logoUrl: string | null
  visibility: AppearanceVisibility
  filings: Filing[]
  background: StationBackground
}
export interface AppearanceConfig {
  name: string | null
  logoAssetId: string | null
  icp: Filing | null
  police: Filing | null
  visibility: AppearanceVisibility
  mode: BackgroundMode
  intervalSeconds: number
  fixedAssetId: string | null
  imageIds: string[]
}
export interface AppearanceEditor {
  scope: 'site' | 'personal'
  revision: number
  config: AppearanceConfig
  defaults: StationAppearance
  effective: StationAppearance
  viewer: SessionViewer
}

interface HomePayload {
  appearance: StationAppearance
  layout: StationLayout
  cards: StationCardData[]
}

export type HomeView = HomePayload & (
  { view: 'public'; network: { mode: 'wan' }; viewer?: never; canPublish?: never }
  | { view: 'personal'; network: { mode: 'auto'; clientNetwork: ClientNetwork }; viewer: SessionViewer; canPublish: boolean }
)

export class ApiError extends Error {
  constructor(readonly status: number, readonly requestId: string | null, readonly code?: string) {
    super('无法读取站点数据')
    this.name = 'ApiError'
  }
}

interface ApiEnvelope {
  code?: unknown
  data?: unknown
  requestId?: unknown
}

async function readEnvelope(response: Response): Promise<ApiEnvelope | undefined> {
  if (!response.headers.get('content-type')?.startsWith('application/json')) return undefined
  try {
    const value: unknown = await response.json()
    return value && typeof value === 'object' && !Array.isArray(value) ? value : undefined
  } catch {
    // 反代或服务不可用时，保留 HTTP 状态，不把 HTML 或 JSON 解析异常交给页面。
    return undefined
  }
}

function apiError(response: Response, payload?: ApiEnvelope) {
  return new ApiError(response.status,
    response.headers.get('x-request-id') ?? (typeof payload?.requestId === 'string' ? payload.requestId : null),
    typeof payload?.code === 'string' ? payload.code : undefined)
}

async function request(path: string, init?: RequestInit): Promise<Response> {
  const response = await fetch(path, {
    ...init,
    headers: { Accept: 'application/json', ...init?.headers },
    cache: 'no-store',
    credentials: 'same-origin',
  })
  if (!response.ok) throw apiError(response, await readEnvelope(response))
  return response
}

async function jsonBody<T>(response: Response): Promise<T> {
  const payload = await readEnvelope(response)
  // 业务码也要成功，拒绝被错误代理的页面和未按约定包装的数据。
  if (!payload || payload.code !== 'OK' || !Object.hasOwn(payload, 'data')) throw apiError(response, payload)
  return payload.data as T
}

async function load<T>(path: string, signal?: AbortSignal): Promise<T> {
  // 请求同源 API；个人视图不能复用浏览器缓存的导航数据。
  return jsonBody<T>(await request(path, { signal }))
}

export const loadHome = (signal?: AbortSignal, publicOnly = false) =>
  load<HomeView>(publicOnly ? '/api/home?view=public' : '/api/home', signal)
export const loadPublicSite = (signal?: AbortSignal) => load<PublicSite>('/api/site/public', signal)
/** 首页测速探针：空操作接口，只用来测量浏览器到站点的往返时间。 */
export const loadPing = (signal?: AbortSignal) => load<null>('/api/ping', signal)
export const loadSession = (signal?: AbortSignal) => load<SessionDetails>('/api/me/session', signal)
export const loadAppearance = (signal?: AbortSignal) => load<AppearanceEditor>('/api/me/appearance', signal)
export const loadProfile = (signal?: AbortSignal) => load<AccountProfile>('/api/me/profile', signal)
export const loadAdminSite = (signal?: AbortSignal) => load<SiteManagement>('/api/admin/site', signal)
/** 账号分页。lastActiveAdminId 是唯一启用中管理员的 id（没有或不止一个时为 null），只用于界面提示，停用校验仍在服务端。 */
export interface ManagedAccountPage extends ResultPage<ManagedAccount> { lastActiveAdminId: string | null }
export const loadManagedAccounts = (q: string, page: number, signal?: AbortSignal) =>
  load<ManagedAccountPage>(`/api/admin/users?${new URLSearchParams({ q, page: String(page) })}`, signal)
export const loadAdminAudit = (page: number, signal?: AbortSignal) =>
  load<ResultPage<AdminAuditItem>>(`/api/admin/audit?${new URLSearchParams({ page: String(page) })}`, signal)

async function writeWithCsrf(path: string, method: 'POST' | 'PATCH' | 'PUT' | 'DELETE', data: object | undefined,
                           signal?: AbortSignal, expectedUsername?: string) {
  // 令牌绑定当前服务器会话，不在登录、退出或换号后复用。
  const { token, viewer } = await load<{ token: string; viewer?: SessionViewer }>('/api/auth/csrf', signal)
  if (expectedUsername !== undefined && viewer?.username !== expectedUsername) {
    throw new ApiError(401, null, 'SESSION_CHANGED')
  }
  const image = data instanceof Blob
  return request(path, {
    method,
    headers: data ? { 'X-CSRF-TOKEN': token, 'Content-Type': image ? 'application/octet-stream' : 'application/json' } : { 'X-CSRF-TOKEN': token },
    body: image ? data : data ? JSON.stringify(data) : undefined,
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
    .then(async (response) => {
      expectStatus(response, 201)
      await jsonBody<null>(response)
    })

export const logout = (signal?: AbortSignal) =>
  writeWithCsrf('/api/auth/logout', 'POST', undefined, signal).then(response => expectStatus(response, 204))

export const saveProfile = (username: string, changes: ProfileChanges, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/profile', 'PATCH', changes, signal, username).then(jsonBody<AccountProfile>)

export const uploadAvatar = (username: string, file: Blob, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/uploads?purpose=avatar', 'POST', file, signal, username).then(jsonBody<UploadedImage>)

export const uploadLogo = (username: string, file: Blob, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/uploads?purpose=logo', 'POST', file, signal, username).then(jsonBody<UploadedImage>)

export const uploadBackgrounds = (username: string, file: Blob, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/uploads/backgrounds', 'POST', file, signal, username).then(jsonBody<UploadedImage[]>)

export const saveAppearance = (username: string, scope: AppearanceEditor['scope'], baseRevision: number,
                               config: AppearanceConfig, signal?: AbortSignal) =>
  writeWithCsrf(`/api/${scope === 'site' ? 'admin' : 'me'}/appearance`, 'PUT', { baseRevision, config }, signal, username)
    .then(jsonBody<AppearanceEditor>)

export const changePassword = (username: string, currentPassword: string, newPassword: string, confirmPassword: string, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/password', 'POST', { currentPassword, newPassword, confirmPassword }, signal, username)
    .then(response => expectStatus(response, 204))

export const saveAdminSite = (username: string, settings: SiteSettingsChanges, signal?: AbortSignal) =>
  writeWithCsrf('/api/admin/site', 'PATCH', settings, signal, username).then(jsonBody<SiteManagement>)

/** 用提交前的图床配置做连通性探测（put→get→delete 回环），不落库；密钥留空沿用已存值。 */
export const testMediaStorage = (username: string, config: MediaStorageDraft, signal?: AbortSignal) =>
  writeWithCsrf('/api/admin/media-storage/test', 'POST', { mediaStorage: config }, signal, username)
    .then(jsonBody<MediaStorageProbeResult>)

export const changeManagedAccountStatus = (username: string, id: string, status: AccountStatus, signal?: AbortSignal) =>
  writeWithCsrf(`/api/admin/users/${encodeURIComponent(id)}/status`, 'PUT', { status }, signal, username)
    .then(response => expectStatus(response, 204))

export const revokeManagedAccountSessions = (username: string, id: string, signal?: AbortSignal) =>
  writeWithCsrf(`/api/admin/users/${encodeURIComponent(id)}/revoke-sessions`, 'POST', undefined, signal, username)
    .then(response => expectStatus(response, 204))

export interface WorkspaceRestoreResult {
  id: string
  revision: number
  cardCount: number
  placedCount: number
  unplacedCount: number
  iconCount: number
}

export interface WorkspaceImportPreview extends Omit<WorkspaceRestoreResult, 'revision'> {
  baseRevision: number
  expiresInSeconds: number
  replaceCardCount: number
  replacePlacedCount: number
}

export async function downloadWorkspaceBackup(username: string, signal?: AbortSignal) {
  const response = await request('/api/me/exports/workspace', { signal })
  // 附件与当次真实会话绑定，哪怕点击后跨标签换号，也不把别的账号文件保存到旧页面。
  if (response.headers.get('x-webstation-backup-owner') !== username) throw new ApiError(401, null, 'SESSION_CHANGED')
  if (!response.headers.get('content-disposition')?.startsWith('attachment')
      || !response.headers.get('content-type')?.startsWith('application/json')) throw apiError(response)
  return response.blob()
}

export const previewWorkspaceImport = (username: string, file: Blob, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/imports/preview', 'POST', file, signal, username).then(jsonBody<WorkspaceImportPreview>)

export const commitWorkspaceImport = (username: string, id: string, signal?: AbortSignal) =>
  writeWithCsrf(`/api/me/imports/${encodeURIComponent(id)}/commit`, 'POST', { confirm: true }, signal, username)
    .then(jsonBody<WorkspaceRestoreResult>)

export const loadCardTemplates = (signal?: AbortSignal) => load<CatalogTemplate[]>('/api/me/plugins', signal)
export const loadAdminPlugins = (signal?: AbortSignal) => load<PluginCatalogEntry[]>('/api/admin/plugins', signal)

export const savePluginDefaults = (username: string, type: string, baseRevision: number, patch: PluginDefaultsPatch, signal?: AbortSignal) =>
  writeWithCsrf(`/api/admin/plugins/${encodeURIComponent(type)}`, 'PATCH', { baseRevision, ...patch }, signal, username)
    .then(jsonBody<PluginCatalogEntry>)

export const saveTemplateListings = (username: string, rows: PluginCatalogEntry[], listed: boolean, signal?: AbortSignal) =>
  writeWithCsrf('/api/admin/plugins/listing', 'PUT', {
    items: rows.map(row => ({ templateId: row.template.templateId, baseRevision: row.revision })), listed, confirm: !listed,
  }, signal, username).then(jsonBody<PluginCatalogEntry[]>)

export const savePluginListing = (username: string, type: string, baseRevision: number, listed: boolean, confirm: boolean, signal?: AbortSignal) =>
  writeWithCsrf(`/api/admin/plugins/${encodeURIComponent(type)}/listing`, 'PUT', { baseRevision, listed, confirm }, signal, username)
    .then(jsonBody<PluginCatalogEntry>)

export const loadCards = (q: string, type: string, page: number, signal?: AbortSignal) =>
  load<CardPage>(`/api/me/cards?${new URLSearchParams({ q, type, page: String(page) })}`, signal)

const cardPath = (id: string) => `/api/me/cards/${encodeURIComponent(id)}`
export const loadCard = (id: string, signal?: AbortSignal) => load<CardSnapshot>(cardPath(id), signal)

export const createCard = (username: string, type: string, baseRevision: number, draft: CardDraft, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/cards', 'POST', { ...draft, type, baseRevision }, signal, username)
    .then(response => { expectStatus(response, 201); return jsonBody<CardSnapshot>(response) })

export const saveCard = (username: string, id: string, baseRevision: number, draft: Partial<CardDraft>, signal?: AbortSignal) =>
  writeWithCsrf(cardPath(id), 'PATCH', { ...draft, baseRevision }, signal, username).then(jsonBody<CardSnapshot>)

export const deleteCard = (username: string, id: string, baseRevision: number, signal?: AbortSignal) =>
  writeWithCsrf(`${cardPath(id)}?baseRevision=${baseRevision}`, 'DELETE', undefined, signal, username)
    .then(response => expectStatus(response, 204))

export const loadGuestLayout = (signal?: AbortSignal) => load<PersonalLayout>('/api/admin/guest-layout', signal)

export const publishGuestLayout = (username: string, data: LayoutSave, signal?: AbortSignal) =>
  writeWithCsrf('/api/admin/guest-layout', 'PUT', data, signal, username).then(jsonBody<LayoutSaved>)

export const loadPersonalLayout = (signal?: AbortSignal) => load<PersonalLayout>('/api/me/layout', signal)

export const savePersonalLayout = (username: string, data: LayoutSave, signal?: AbortSignal) =>
  writeWithCsrf('/api/me/layout', 'PUT', data, signal, username).then(jsonBody<LayoutSaved>)

export interface WeatherLocation { city: string; latitude: number | null; longitude: number | null; lookupOnly?: boolean }
export interface WeatherData {
  temperature: number; feels: number; humidity: number; wind: number; code: number; day: boolean
  hours: { time: string; temperature: number; code: number; precipitation: number }[]
  days: { date: string; code: number; min: number; max: number; sunrise: string; sunset: string; daylight: number }[]
  air: { aqi: number; pm25: number | null; standard?: string; category?: string | null } | null
  source?: string; attributions?: string[]
  alerts: { title: string; description: string }[] | null
}
export const searchWeatherLocations = (q: string, signal?: AbortSignal) =>
  load<WeatherLocation[]>('/api/me/weather/locations?q=' + encodeURIComponent(q), signal)
export const locateWeatherCity = (latitude: number, longitude: number, signal?: AbortSignal) =>
  load<WeatherLocation[]>('/api/me/weather/locate?' + new URLSearchParams({
    latitude: latitude.toFixed(2), longitude: longitude.toFixed(2),
  }), signal)
export const loadCardWeather = (ids: string[], personal: boolean) =>
  load<Record<string, WeatherData | null>>((personal ? '/api/me/weather' : '/api/public/weather') + '?ids=' + ids.join(','))
export const previewWeather = (params: URLSearchParams, signal?: AbortSignal) =>
  load<WeatherData | null>('/api/me/weather/preview?' + params.toString(), signal)

export interface QWeatherSettings { enabled: boolean; host: string; keySet: boolean; perMinute: number }
export interface QWeatherDraft { enabled: boolean; host: string; key: string; perMinute: number }
export const loadQWeatherSettings = (signal?: AbortSignal) => load<QWeatherSettings>('/api/admin/weather', signal)
export const saveQWeatherSettings = (username: string, draft: QWeatherDraft, signal?: AbortSignal) =>
  writeWithCsrf('/api/admin/weather', 'PATCH', draft, signal, username).then(jsonBody<QWeatherSettings>)
