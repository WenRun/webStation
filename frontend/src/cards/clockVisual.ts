// 城市坐标用于地图标点，时区仍由 IANA 数据决定。
const coordinates: Record<string, [number, number]> = {
  'los-angeles': [-118.24, 34.05], 'new-york': [-74, 40.71], 'sao-paulo': [-46.63, -23.55],
  london: [-.13, 51.51], paris: [2.35, 48.86], moscow: [37.62, 55.75], dubai: [55.27, 25.2],
  tokyo: [139.69, 35.68], seoul: [126.98, 37.57], singapore: [103.82, 1.35],
  sydney: [151.21, -33.87], auckland: [174.76, -36.85],
}

export function cityVisual(now: Date, id: string, zone: string) {
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-GB', {
    timeZone: zone, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric',
  }).formatToParts(now).map(p => [p.type, p.value]))
  const hour = Number(parts.hour), minute = Number(parts.minute)
  // 比较墙上日期，以设备当地日期为基准，正确处理跨日与夏令时。
  const there = Date.UTC(Number(parts.year), Number(parts.month) - 1, Number(parts.day), hour, minute)
  const here = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate(), now.getHours(), now.getMinutes())
  const delta = Math.floor(there / 86400000) - Math.floor(here / 86400000)
  const offset = (there - here) / 3600000
  const relative = delta === 0 ? '今天' : delta === 1 ? '明天' : delta === -1 ? '昨天' : `${parts.month}/${parts.day}`
  const [longitude, latitude] = coordinates[id] ?? [0, 0]
  return { hour, minute, longitude, latitude, night: hour < 6 || hour >= 18,
    time: `${parts.hour}:${parts.minute}`, offset: `${relative} ${offset ? (offset > 0 ? '+' : '−') + Math.abs(offset) + 'h' : '±0h'}` }
}

// 近似太阳赤纬与 UTC 时角仅用于昼夜示意图。
export function nightPath(now: Date) {
  const rad = Math.PI / 180
  const day = (now.getTime() - Date.UTC(now.getUTCFullYear(), 0, 0)) / 86400000
  const tilt = 23.44 * Math.sin((day - 81) * 2 * Math.PI / 365.25) * rad
  const noon = 360 - now.getUTCHours() * 15 - now.getUTCMinutes() / 4
  const pole = tilt >= 0 ? 180 : 0
  let path = 'M0 ' + pole
  for (let x = 0; x <= 360; x += 2) {
    const latitude = Math.atan(-Math.cos((x - noon) * rad) / (Math.tan(tilt) || 1e-6)) / rad
    path += ` L${x} ${(90 - latitude).toFixed(1)}`
  }
  return path + ` L360 ${pole}Z`
}

export function skyPeriod(hour: number) {
  return hour < 5 || hour >= 22 ? 'night' : hour < 7 ? 'dawn' : hour < 11 ? 'morning'
    : hour < 16 ? 'day' : hour < 19 ? 'sunset' : 'dusk'
}

export function calendarVisual(now: Date) {
  const year = now.getFullYear(), month = now.getMonth(), day = now.getDate()
  const monday = (now.getDay() + 6) % 7
  const first = (new Date(year, month, 1).getDay() + 6) % 7
  const count = new Date(year, month + 1, 0).getDate()
  return {
    weekday: '一二三四五六日'[monday],
    week: Array.from({ length: 7 }, (_, i) => ({ day: new Date(year, month, day - monday + i).getDate(), current: i === monday })),
    month: [...Array.from({ length: first }, () => ({ day: '', current: false })),
      ...Array.from({ length: count }, (_, i) => ({ day: String(i + 1), current: i + 1 === day }))],
  }
}
