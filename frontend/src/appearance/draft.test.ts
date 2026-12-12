import { describe, expect, it } from 'vitest'
import { encodeBackgroundBatch, inheritAppearance, withGallery } from './draft'
import { initialBackgroundIndex, nextBackgroundIndex } from '../station/background'
import type { StationBackground } from '../app/api'

const background = (mode: StationBackground['mode'], ids = ['x', 'y', 'z'], fixedAssetId = 'y'): StationBackground => ({
  mode, images: ids.map(id => ({ id, url: id, mobileUrl: `${id}-mobile` })), fixedAssetId, intervalSeconds: 15,
})

describe('appearance gallery', () => {
  it('picks within the gallery, cycles in order and falls back to the first fixed image', () => {
    expect(initialBackgroundIndex(background('random'), () => 0.7)).toBe(2)
    expect(initialBackgroundIndex(background('rotation'))).toBe(0)
    expect(nextBackgroundIndex(0, 3)).toBe(1)
    expect(nextBackgroundIndex(2, 3)).toBe(0)
    expect(initialBackgroundIndex(background('fixed'))).toBe(1)
    expect(initialBackgroundIndex(background('fixed', ['z']))).toBe(0)
    expect(initialBackgroundIndex(background('builtin', []))).toBe(-1)
  })

  it('uses the first remaining image without discarding other options', () => {
    const base = { ...inheritAppearance(), fixedAssetId: 'y', imageIds: ['x', 'y', 'z'], name: '名称' }
    expect(withGallery(base, ['z', 'x'])).toMatchObject({ fixedAssetId: 'z', name: '名称' })
    expect(withGallery(base, [])).toMatchObject({ fixedAssetId: null, imageIds: [] })
    expect(inheritAppearance().visibility).toEqual({ logo: null, name: null, filings: null })
  })

  it('frames raw files atomically in original order', async () => {
    const packet = encodeBackgroundBatch([new Blob([Uint8Array.of(1, 2)]), new Blob([Uint8Array.of(3)])])
    expect([...new Uint8Array(await packet.arrayBuffer())]).toEqual([2, 0, 0, 0, 2, 1, 2, 0, 0, 0, 1, 3])
  })
})
