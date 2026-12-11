import type { EffectiveNetwork } from '../station/network'

export const LINK_URL_LIMIT = 2048
export const codePointLength = (value: string) => [...value].length

export function safeHttpLink(value: unknown): string | undefined {
  if (typeof value !== 'string' || !value || codePointLength(value) > LINK_URL_LIMIT) return undefined
  const authority = /^https?:\/\/([^/?#]+)/i.exec(value)?.[1]
  // 不把相对链接、带凭据的地址或浏览器会自动吞掉的空白/控制字符放进 href。
  if (!authority || authority.includes('@') || authority.endsWith(':')
      || /[\p{White_Space}\p{Cc}\p{Cs}\\]/u.test(value) || /%(?![0-9a-f]{2})/i.test(value)) return undefined
  try {
    const url = new URL(value)
    return (url.protocol === 'https:' || url.protocol === 'http:') && url.hostname && !url.username && !url.password ? value : undefined
  } catch {
    return undefined
  }
}

export interface AddressOption { mode: EffectiveNetwork; url: string }

export function linkAddresses(config: Record<string, unknown> | undefined, personal: boolean) {
  // 即使调用方传错数据，也不为访客构造任何内网 href 或提示。
  return { lan: personal ? safeHttpLink(config?.lanUrl) : undefined, wan: safeHttpLink(config?.wanUrl) }
}

export function addressOptions(addresses: ReturnType<typeof linkAddresses>): AddressOption[] {
  const { lan, wan } = addresses
  return [...(lan ? [{ mode: 'lan' as const, url: lan }] : []), ...(wan ? [{ mode: 'wan' as const, url: wan }] : [])]
}

export function missingAddressMessage(mode: EffectiveNetwork, options: readonly AddressOption[]) {
  if (!options.length) return '这张卡片没有可用的地址。'
  return mode === 'lan' ? '未配置内网地址。你可以主动打开外网地址。' : '仅配置内网地址。你可以主动打开内网地址。'
}

export interface AddressChoice {
  title: string
  options: AddressOption[]
  missing?: EffectiveNetwork
}

export interface CardNavigation {
  mode: EffectiveNetwork
  personal: boolean
  chooseAddress: (choice: AddressChoice, trigger: HTMLElement) => void
}
