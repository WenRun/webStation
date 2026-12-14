import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { notify, TOAST_MS, toast } from './toast'

describe('toast', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.clearAllTimers())

  it('shows the latest message and clears it after the timeout', () => {
    notify('已保存')
    expect(toast.text).toBe('已保存')
    vi.advanceTimersByTime(TOAST_MS)
    expect(toast.text).toBe('')
  })

  it('replaces an earlier message and restarts the timer', () => {
    notify('第一条')
    vi.advanceTimersByTime(TOAST_MS - 100)
    notify('第二条')
    vi.advanceTimersByTime(TOAST_MS - 100)
    expect(toast.text).toBe('第二条')
    vi.advanceTimersByTime(100)
    expect(toast.text).toBe('')
  })

  it('changes the id even for repeated text so screen readers announce it again', () => {
    notify('相同文案')
    const first = toast.id
    notify('相同文案')
    expect(toast.id).toBe(first + 1)
  })
})
