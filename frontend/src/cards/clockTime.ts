// zh-CN 时间格式化：所有展示都按访问设备的本地时区即时计算，服务端不保存时刻。
// 预置城市与后端 ClockCardPlugin 的白名单保持同一份语义（id、名称、IANA 时区）。

export type TimeFormat = '24' | '12'

export interface WorldCity {
  id: string
  name: string
  zone: string
  /** 世界时钟城市下的小字说明，沿用设计稿的静态文案。 */
  subtitle: string
}

export const WORLD_CITIES: readonly WorldCity[] = [
  { id: 'los-angeles', name: '洛杉矶', zone: 'America/Los_Angeles', subtitle: '美国 · 西海岸' },
  { id: 'new-york', name: '纽约', zone: 'America/New_York', subtitle: '美国 · 东海岸' },
  { id: 'sao-paulo', name: '圣保罗', zone: 'America/Sao_Paulo', subtitle: '巴西 · 圣保罗' },
  { id: 'london', name: '伦敦', zone: 'Europe/London', subtitle: '英国 · 格林威治' },
  { id: 'paris', name: '巴黎', zone: 'Europe/Paris', subtitle: '法国 · 巴黎' },
  { id: 'moscow', name: '莫斯科', zone: 'Europe/Moscow', subtitle: '俄罗斯 · 莫斯科' },
  { id: 'dubai', name: '迪拜', zone: 'Asia/Dubai', subtitle: '阿联酋 · 迪拜' },
  { id: 'tokyo', name: '东京', zone: 'Asia/Tokyo', subtitle: '日本 · 标准时间' },
  { id: 'seoul', name: '首尔', zone: 'Asia/Seoul', subtitle: '韩国 · 首尔' },
  { id: 'singapore', name: '新加坡', zone: 'Asia/Singapore', subtitle: '新加坡' },
  { id: 'sydney', name: '悉尼', zone: 'Australia/Sydney', subtitle: '澳大利亚 · 悉尼' },
  { id: 'auckland', name: '奥克兰', zone: 'Pacific/Auckland', subtitle: '新西兰 · 奥克兰' },
]

/** 世界时钟样式的缺省三城，与设计稿一致。 */
export const DEFAULT_CITY_IDS = ['los-angeles', 'london', 'tokyo'] as const

export function worldCity(id: string): WorldCity | undefined {
  return WORLD_CITIES.find(city => city.id === id)
}

const format = (options: Intl.DateTimeFormatOptions, zone?: string) =>
  new Intl.DateTimeFormat('zh-CN', zone === undefined ? options : { ...options, timeZone: zone })

/** 「12月14日」形式的日期。 */
export function longDate(now: Date): string {
  return format({ month: 'long', day: 'numeric' }).format(now)
}

/** 「星期一」形式的星期。 */
export function longWeekday(now: Date): string {
  return format({ weekday: 'long' }).format(now)
}

/** 「十二月」形式的月份。 */
export function monthName(now: Date): string {
  return format({ month: 'long' }).format(now)
}

/** 「周一」形式的短星期。 */
export function shortWeekday(now: Date, zone?: string): string {
  return format({ weekday: 'short' }, zone).format(now)
}

/** 轻盈数字侧栏的紧凑日期：「周一 12/14」。分段拼装，避免不同 ICU 版本组合顺序不一致。 */
export function shortDate(now: Date, zone?: string): string {
  return `${shortWeekday(now, zone)} ${format({ month: 'numeric', day: 'numeric' }, zone).format(now)}`
}

/** 翻页数字底栏的日期：「12月14日 周一」。 */
export function flipDate(now: Date): string {
  return `${longDate(now)} ${shortWeekday(now)}`
}

/** 极光时刻的长日期：「星期一 12月14日」。 */
export function auroraDate(now: Date): string {
  return `${longWeekday(now)} ${longDate(now)}`
}

/** 按时段返回的问候语，分档沿用设计稿。 */
export function greeting(hour: number): string {
  if (hour < 6) return '夜深了，记得休息'
  if (hour < 11) return '早上好，开启新一天'
  if (hour < 14) return '午间好好享受生活'
  if (hour < 18) return '愿下午也有好心情'
  return '晚上好，放松一下'
}

export interface ClockParts {
  hh: string
  mm: string
  ss: string
  /** 12 小时制的上午/下午标记；24 小时制为空字符串。 */
  meridiem: string
}

/** 本地时间的钟面数值；12 小时制用 1–12 并带上午/下午标记。 */
export function timeParts(now: Date, format: TimeFormat): ClockParts {
  const hh = now.getHours()
  const parts = {
    hh: String(format === '12' ? hh % 12 || 12 : hh).padStart(2, '0'),
    mm: String(now.getMinutes()).padStart(2, '0'),
    ss: String(now.getSeconds()).padStart(2, '0'),
    meridiem: format === '12' ? (hh < 12 ? '上午' : '下午') : '',
  }
  return parts
}

/** 世界城市当前时刻（24 小时制，随夏令时变化）。 */
export function zoneTime(now: Date, zone: string): string {
  return format({ hour: '2-digit', minute: '2-digit', hour12: false }, zone).format(now)
}

/** 世界城市的当地日期：「周一 12/14」。 */
export function zoneDay(now: Date, zone: string): string {
  return shortDate(now, zone)
}
