export type EffectiveNetwork = 'lan' | 'wan'
export type NetworkPreference = 'auto' | EffectiveNetwork
export const networkLabels = { auto: '自动', lan: '内网', wan: '外网' } as const

export interface NetworkStatus {
  choice: NetworkPreference
  effective: EffectiveNetwork
  editable: boolean
}

export function effectiveNetwork(choice: NetworkPreference, browserOrigin: string, lanOrigins: readonly string[]): EffectiveNetwork {
  // 后端已经规范化配置；只完整匹配浏览器 origin，不探测设备位置，不信任转发头，也不授予权限。
  return choice === 'auto' ? (lanOrigins.includes(browserOrigin) ? 'lan' : 'wan') : choice
}

type PreferenceStorage = Pick<Storage, 'getItem' | 'setItem'>
const browserStorage = () => window.localStorage
export const preferenceKey = (username: string) => `webstation:network-mode:${username.toLowerCase()}`

export function readNetworkPreference(username: string, storage: () => PreferenceStorage = browserStorage): NetworkPreference {
  try {
    const saved = storage().getItem(preferenceKey(username))
    return saved === 'lan' || saved === 'wan' ? saved : 'auto'
  } catch {
    return 'auto'
  }
}

export function rememberNetworkPreference(username: string, mode: NetworkPreference, storage: () => PreferenceStorage = browserStorage) {
  try {
    // 用户名按服务端唯一、不区分大小写的规则归一化；只存模式，绝不缓存地址、布局或会话。
    storage().setItem(preferenceKey(username), mode)
  } catch {
    // 禁用站点存储时仍可在当前页面切换，不阻断导航。
  }
}
