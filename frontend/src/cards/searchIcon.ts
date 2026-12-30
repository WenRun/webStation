import { ICON_SIZE } from './searchNavigate'

// 仅在本地解码并等比缩放，提交固定长度的像素，不携带文件名、元数据、脚本或远程地址。
export async function readEngineIcon(file: File): Promise<string> {
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size > 256 * 1024) throw new Error()
  const image = await createImageBitmap(file)
  try {
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = ICON_SIZE
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error()
    const ratio = ICON_SIZE / Math.max(image.width, image.height)
    const w = image.width * ratio, h = image.height * ratio
    ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(image, (ICON_SIZE - w) / 2, (ICON_SIZE - h) / 2, w, h)
    return 'rgba:' + btoa(String.fromCharCode(...ctx.getImageData(0, 0, ICON_SIZE, ICON_SIZE).data))
  } finally {
    image.close()
  }
}
