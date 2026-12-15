import { describe, expect, it } from 'vitest'
import {
  DEFAULT_CITY_IDS, WORLD_CITIES, auroraDate, flipDate, greeting, longDate, longWeekday, monthName,
  shortDate, timeParts, worldCity, zoneDay, zoneTime,
} from './clockTime'

describe('预置世界城市', () => {
  it('缺省三城与设计稿一致，且每个 id 都能取回城市', () => {
    expect(DEFAULT_CITY_IDS).toEqual(['los-angeles', 'london', 'tokyo'])
    for (const id of DEFAULT_CITY_IDS) expect(worldCity(id)?.zone).toBeTypeOf('string')
    expect(WORLD_CITIES.length).toBeGreaterThanOrEqual(12)
    expect(worldCity('berlin')).toBeUndefined()
  })
})

describe('本地时间格式化', () => {
  const morning = new Date(2026, 11, 14, 9, 41, 5)
  const midnight = new Date(2026, 11, 15, 0, 3, 27)

  it('24 小时制输出零填充时分秒且无上午/下午标记', () => {
    expect(timeParts(morning, '24')).toEqual({ hh: '09', mm: '41', ss: '05', meridiem: '' })
    expect(timeParts(midnight, '24')).toEqual({ hh: '00', mm: '03', ss: '27', meridiem: '' })
  })

  it('12 小时制区分上午下午，零点与中午归位 12', () => {
    expect(timeParts(morning, '12')).toEqual({ hh: '09', mm: '41', ss: '05', meridiem: '上午' })
    expect(timeParts(new Date(2026, 11, 14, 13, 5, 0), '12')).toEqual({ hh: '01', mm: '05', ss: '00', meridiem: '下午' })
    expect(timeParts(midnight, '12').meridiem).toBe('上午')
    expect(timeParts(midnight, '12').hh).toBe('12')
    expect(timeParts(new Date(2026, 11, 14, 12, 0, 0), '12')).toEqual({ hh: '12', mm: '00', ss: '00', meridiem: '下午' })
  })

  it('日期与星期按 zh-CN 输出', () => {
    expect(longDate(morning)).toBe('12月14日')
    expect(longWeekday(morning)).toBe('星期一')
    expect(monthName(morning)).toBe('十二月')
    expect(shortDate(morning)).toBe('周一 12/14')
    expect(flipDate(morning)).toBe('12月14日 周一')
    expect(auroraDate(morning)).toBe('星期一 12月14日')
  })

  it('问候语按小时分档，跨午夜后回到夜间文案', () => {
    expect(greeting(3)).toBe('夜深了，记得休息')
    expect(greeting(8)).toBe('早上好，开启新一天')
    expect(greeting(12)).toBe('午间好好享受生活')
    expect(greeting(16)).toBe('愿下午也有好心情')
    expect(greeting(21)).toBe('晚上好，放松一下')
  })
})

describe('世界城市时间', () => {
  // 2026-12-14 09:41 本地（UTC+8）对应东京 10:41、伦敦 01:41，洛杉矶仍在前一天 17:41。
  const moment = new Date(Date.UTC(2026, 11, 14, 1, 41, 0))

  it('按 IANA 时区计算城市时间与当地日期', () => {
    expect(zoneTime(moment, 'Asia/Tokyo')).toBe('10:41')
    expect(zoneTime(moment, 'Europe/London')).toBe('01:41')
    expect(zoneDay(moment, 'America/Los_Angeles')).toBe('周日 12/13')
    expect(zoneDay(moment, 'Asia/Tokyo')).toBe('周一 12/14')
  })
})
