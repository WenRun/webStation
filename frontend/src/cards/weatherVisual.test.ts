import { describe, expect, it } from 'vitest'
import { dayLabel, hourLabel, temperature, weatherCondition } from './weatherVisual'

describe('天气展示', () => {
  it('转换温度并保持原始摄氏数据', () => {
    expect(temperature(0, 'F')).toBe('32°')
    expect(temperature(-10, 'C')).toBe('-10°')
  })
  it('区分昼夜和天气代码', () => {
    expect(weatherCondition(0, false).icon).toBe('moon')
    expect(weatherCondition(71).icon).toBe('snow')
    expect(weatherCondition(95).icon).toBe('storm')
    expect(weatherCondition(61).icon).toBe('rain')
  })
  it('使用地点日期和时间，不转换为设备时区', () => {
    expect(dayLabel('2026-12-31', 1)).toBe('周四')
    expect(hourLabel('2026-12-31T15:00')).toBe('15:00')
  })
})
