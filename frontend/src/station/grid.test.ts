import { describe, expect, it } from 'vitest'
import { gridStyle, readingOrder, spansPhone, tabletSpan } from './grid'

const rect = (cardId: string, x: number, y: number, w = 6, h = 1) => ({ cardId, x, y, w, h })

describe('responsive grid spans', () => {
  it('halves the desktop width on tablets but keeps short cards at four columns', () => {
    expect(tabletSpan(4)).toBe(4)
    expect(tabletSpan(6)).toBe(4)
    expect(tabletSpan(7)).toBe(4)
    expect(tabletSpan(8)).toBe(4)
    expect(tabletSpan(9)).toBe(5)
    expect(tabletSpan(12)).toBe(6)
    expect(tabletSpan(24)).toBe(12)
    expect(tabletSpan(48)).toBe(12)
  })

  it('gives tall or half-width cards a full row on phones', () => {
    expect(spansPhone(6, 1)).toBe(false)
    expect(spansPhone(11, 1)).toBe(false)
    expect(spansPhone(12, 1)).toBe(true)
    expect(spansPhone(6, 2)).toBe(true)
    expect(spansPhone(24, 3)).toBe(true)
  })

  it('emits one-based grid variables and the tablet span', () => {
    expect(gridStyle({ x: 0, y: 2, w: 5, h: 2 })).toEqual({ '--grid-x': 1, '--grid-y': 3, '--grid-w': 5, '--grid-h': 2, '--tablet-w': 4 })
  })

  it('orders cards by row, then column, then id', () => {
    const sorted = [rect('b', 0, 0), rect('a', 3, 0), rect('z', 0, 0), rect('c', 0, 1)].sort(readingOrder)
    expect(sorted.map(item => item.cardId)).toEqual(['b', 'z', 'a', 'c'])
  })
})
