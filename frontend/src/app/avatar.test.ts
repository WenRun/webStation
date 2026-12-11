import { describe, expect, it } from 'vitest'
import { AVATAR_MAX_BYTES, avatarFileError } from './avatar'

describe('avatar selection', () => {
  it('stops empty, large and clearly unsupported files before transfer', () => {
    expect(avatarFileError({ size: 0, type: 'image/png' })).toContain('非空')
    expect(avatarFileError({ size: AVATAR_MAX_BYTES + 1, type: 'image/webp' })).toContain('512 KiB')
    expect(avatarFileError({ size: 1, type: 'image/svg+xml' })).toContain('WebP')
  })

  it('allows unknown MIME for authoritative server-side validation', () => {
    expect(avatarFileError({ size: 22, type: '' })).toBe('')
    expect(avatarFileError({ size: AVATAR_MAX_BYTES, type: 'image/webp' })).toBe('')
  })
})
