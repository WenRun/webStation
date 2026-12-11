export const AVATAR_MAX_BYTES = 512 * 1024

export function avatarFileError(file: Pick<File, 'size' | 'type'>) {
  if (file.size === 0) return '请选择非空图片。'
  if (file.size > AVATAR_MAX_BYTES) return '头像文件不能超过 512 KiB。'
  // 部分设备不报告 WebP 的 MIME；接受未知声明，由服务端根据原始字节校验。
  if (file.type && !['image/png', 'image/jpeg', 'image/webp', 'application/octet-stream'].includes(file.type)) {
    return '请选择 PNG、JPEG 或 WebP 图片。'
  }
  return ''
}
