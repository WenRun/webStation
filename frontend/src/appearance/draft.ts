import type { AppearanceConfig } from '../app/api'

export const GALLERY_LIMIT = 8
export const BACKGROUND_MAX_BYTES = 2 * 1024 * 1024
export const LOGO_MAX_BYTES = 512 * 1024

export function inheritAppearance(): AppearanceConfig {
  return { name: null, logoAssetId: null, icp: null, police: null, visibility: { logo: null, name: null, filings: null },
    mode: 'fixed', fixedAssetId: null, intervalSeconds: 15, imageIds: [] }
}

export function withGallery(config: AppearanceConfig, imageIds: string[]): AppearanceConfig {
  return { ...config, imageIds, fixedAssetId: config.fixedAssetId && imageIds.includes(config.fixedAssetId)
    ? config.fixedAssetId : imageIds[0] ?? null }
}

export function imageError(files: readonly File[], maxBytes: number) {
  if (files.some(file => file.size === 0 || file.size > maxBytes)) return `请选择不超过 ${maxBytes / 1024} KiB 的非空图片。`
  if (files.some(file => file.type && !['image/png', 'image/jpeg', 'image/webp', 'application/octet-stream'].includes(file.type))) {
    return '请选择静态 PNG、JPEG 或 WebP 图片。'
  }
  return ''
}

export function encodeBackgroundBatch(files: readonly Blob[]): Blob {
  // 有界原始字节帧：1 字节件数，然后逐件 4 字节网络序长度和原文件，不经 Base64 或本地存储。
  const data: BlobPart[] = [Uint8Array.of(files.length)]
  for (const file of files) {
    const length = new ArrayBuffer(4)
    new DataView(length).setUint32(0, file.size)
    data.push(length, file)
  }
  return new Blob(data, { type: 'application/octet-stream' })
}
