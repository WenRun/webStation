import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { subscribeClock } from './clockTicker'

describe('共享走时节拍', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it('订阅后立即广播一次，并随定时器每秒广播', () => {
    const updates: Date[] = []
    const unsubscribe = subscribeClock(now => updates.push(now))
    expect(updates.length).toBe(1)
    vi.advanceTimersByTime(2500)
    expect(updates.length).toBe(3)
    unsubscribe()
    vi.advanceTimersByTime(3000)
    expect(updates.length).toBe(3)
  })

  it('多张卡共享同一节拍，全部退订后停止', () => {
    let first = 0
    let second = 0
    const stopFirst = subscribeClock(() => first++)
    const stopSecond = subscribeClock(() => second++)
    vi.advanceTimersByTime(1000)
    expect(first).toBe(2)
    expect(second).toBe(2)
    stopFirst()
    vi.advanceTimersByTime(1000)
    expect(first).toBe(2)
    expect(second).toBe(3)
    stopSecond()
    vi.advanceTimersByTime(2000)
    expect(second).toBe(3)
  })
})
