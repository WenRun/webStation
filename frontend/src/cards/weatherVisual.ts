export type WeatherIcon = 'sun' | 'partly' | 'cloud' | 'rain' | 'snow' | 'storm' | 'fog' | 'moon'
export function weatherCondition(code: number, day = true): { icon: WeatherIcon; label: string } {
  if (code === 0) return { icon: day ? 'sun' : 'moon', label: '晴' }
  if (code <= 2) return { icon: 'partly', label: '晴间多云' }
  if (code === 3) return { icon: 'cloud', label: '阴' }
  if (code <= 48) return { icon: 'fog', label: '雾' }
  if (code >= 95) return { icon: 'storm', label: '雷雨' }
  if ((code >= 71 && code <= 77) || code === 85 || code === 86) return { icon: 'snow', label: '雪' }
  return { icon: 'rain', label: '雨' }
}
export const temperature = (value: number, unit: unknown) => Math.round(unit === 'F' ? value * 9 / 5 + 32 : value) + '°'
export const hourLabel = (time: string) => time?.slice(11, 16) || '—'
export function dayLabel(date: string, index: number) {
  if (index === 0) return '今天'
  const day = new Date(date + 'T12:00:00Z').getUTCDay()
  return Number.isNaN(day) ? '—' : '周' + '日一二三四五六'[day]
}
