import { describe, expect, it } from 'vitest'
import { calendarVisual, cityVisual, nightPath, skyPeriod } from './clockVisual'

describe('时钟视觉数据', () => {
  it('按周一开周处理跨月和闰日', () => {
    const result = calendarVisual(new Date(2024, 1, 29, 12))
    expect(result.weekday).toBe('四')
    expect(result.week.map(d => d.day)).toEqual([26, 27, 28, 29, 1, 2, 3])
    expect(result.month.filter(d => d.current)).toEqual([{ day: '29', current: true }])
    expect(result.month.filter(d => d.day)).toHaveLength(29)
  })
  it('城市时间随夏令时变化并提供地图坐标', () => {
    const winter = cityVisual(new Date('2024-01-15T12:00:00Z'), 'london', 'Europe/London')
    const summer = cityVisual(new Date('2024-07-15T12:00:00Z'), 'london', 'Europe/London')
    expect(winter.time).toBe('12:00')
    expect(summer.time).toBe('13:00')
    expect(summer.longitude).toBeCloseTo(-.13)
    expect(summer.night).toBe(false)
    expect(nightPath(new Date('2024-07-15T12:00:00Z'))).toMatch(/^M0 .*Z$/)
  })
  it('按本地小时切换天景', () => {
    expect([0, 5, 7, 11, 16, 19, 22].map(skyPeriod))
      .toEqual(['night', 'dawn', 'morning', 'day', 'sunset', 'dusk', 'night'])
  })
})
