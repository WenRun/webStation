import type { ClientNetwork } from '../app/api'

export type EffectiveNetwork = 'lan' | 'wan'
export type NetworkPreference = 'auto' | EffectiveNetwork
export const networkLabels = { auto: '自动', lan: '内网', wan: '外网' } as const

export interface NetworkStatus {
  choice: NetworkPreference
  effective: EffectiveNetwork
  editable: boolean
}

/** 访问 webStation 所用的主机是否是内网地址：私有网段、回环、链路本地、叠加网络（100.64.0.0/10）、IPv6 本地范围，或 localhost、.local 域名。 */
export function isLanHostname(hostname: string): boolean {
  // 浏览器把 IPv6 字面量写成 [::1]；结尾的点不参与比较。
  const host = hostname.trim().toLowerCase().replace(/^\[|\]$/g, '').replace(/\.$/, '')
  if (!host) return false
  if (host === 'localhost' || host.endsWith('.localhost') || host.endsWith('.local')) return true
  const v4 = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(host)
  if (v4) {
    const octets = v4.slice(1).map(Number)
    const [a = 0, b = 0] = octets
    return octets.every(value => value <= 255)
      && (a === 10 || a === 127 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168)
        || (a === 169 && b === 254) || (a === 100 && b >= 64 && b <= 127))
  }
  if (host.includes(':')) {
    // ::ffff:a.b.c.d 是内嵌的 IPv4，按它判断；其余只认回环、唯一本地范围 fc00::/7 和链路本地 fe80::/10。
    const mapped = /^::ffff:(\d{1,3}(?:\.\d{1,3}){3})$/.exec(host)
    if (mapped) return isLanHostname(mapped[1]!)
    const first = Number.parseInt(host.split(':')[0] || '0', 16)
    return host === '::1' || (first & 0xfe00) === 0xfc00 || (first & 0xffc0) === 0xfe80
  }
  return false
}

export function effectiveNetwork(choice: NetworkPreference, hostname: string, clientNetwork: ClientNetwork = 'unknown'): EffectiveNetwork {
  // 自动模式只看两条线索：访问地址本身是内网地址，或服务端经部署者信任的反向代理看到访客来自内网。
  // 不探测设备位置，也不授予权限；手动选择总是优先。
  if (choice !== 'auto') return choice
  return isLanHostname(hostname) || clientNetwork === 'lan' ? 'lan' : 'wan'
}

/** 到站点的响应时间：毫秒数；探针失败或超时记为 'failed'。 */
export type Latency = number | 'failed'
export type LatencyTier = 'good' | 'fair' | 'poor'

/** 100 ms 以内较快，300 ms 以内一般，更长或测不到算慢。角标文字和状态圆点共用这一档颜色。 */
export function latencyTier(latency: Latency): LatencyTier {
  return latency === 'failed' || latency > 300 ? 'poor' : latency > 100 ? 'fair' : 'good'
}

export const latencyTierLabels = { good: '较快', fair: '一般', poor: '较慢' } as const
export const latencyText = (latency: Latency): string => latency === 'failed' ? '—' : `${latency}ms`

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
