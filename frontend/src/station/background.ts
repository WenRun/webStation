import type { StationBackground } from '../app/api'

export function initialBackgroundIndex(background: StationBackground, random = Math.random) {
  if (!background.images.length || background.mode === 'builtin') return -1
  if (background.mode === 'fixed') {
    return Math.max(0, background.images.findIndex(image => image.id === background.fixedAssetId))
  }
  return background.mode === 'random' ? Math.min(background.images.length - 1, Math.floor(random() * background.images.length)) : 0
}

export const nextBackgroundIndex = (index: number, length: number) => length ? (index + 1) % length : -1
