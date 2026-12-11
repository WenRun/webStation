import type { CardDraft } from '../app/api'

import { codePointLength, LINK_URL_LIMIT, safeHttpLink } from './linkNavigation'

export const CARD_TITLE_LIMIT = 64
export { codePointLength, LINK_URL_LIMIT } from './linkNavigation'

export function buildLinkDraft(input: { title: string; style: string; lanUrl: string; wanUrl: string }):
  { draft: CardDraft } | { error: string } {
  const title = input.title.trim()
  if (!title || codePointLength(title) > CARD_TITLE_LIMIT || /[\p{Cc}\p{Cs}]/u.test(title)) {
    return { error: `请输入有效的卡片名称，不超过 ${CARD_TITLE_LIMIT} 个字符。` }
  }
  const lanUrl = input.lanUrl.trim()
  const wanUrl = input.wanUrl.trim()
  if ((!lanUrl && !wanUrl) || (lanUrl && !safeHttpLink(lanUrl)) || (wanUrl && !safeHttpLink(wanUrl))) {
    return { error: `至少填写一个有效的 HTTP(S) 地址；地址不能包含账号或密码，单个地址不超过 ${LINK_URL_LIMIT} 个字符。` }
  }
  // 清空的一侧不出现在新配置中；服务端整体替换该卡的配置。
  const config = { ...(lanUrl ? { lanUrl } : {}), ...(wanUrl ? { wanUrl } : {}) }
  return { draft: { title, style: input.style, config } }
}
