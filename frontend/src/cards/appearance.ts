// 卡片外观定制：结构化选项（透明度、内容缩放、边框、背景色、内边距档位），
// 不提供自定义 CSS。个人与访客画布按各自的卡片实例应用样式。
// 与后端 CardAppearance 白名单保持同一份语义：非法值在提交前就被拒绝。

export interface CardAppearance {
  opacity?: number
  backgroundOpacity?: number
  contentScale?: number
  paddingX?: number
  paddingY?: number
  fontScale?: 'small' | 'standard' | 'large'
  padding?: 'compact' | 'standard' | 'wide'
  background?: string
  border?: { color?: string; width?: number; radius?: number }
}

export const CARD_APPEARANCE_LIMITS = {
  minOpacity: 0.3,
  maxBorderWidth: 6,
  maxBorderRadius: 28,
  minContentScale: 50,
  maxContentScale: 150,
  maxPadding: 64,
} as const

export type FontScaleTier = NonNullable<CardAppearance['fontScale']>
export type PaddingTier = NonNullable<CardAppearance['padding']>

// 内容缩放档：文字与卡片内容整体缩放，zoom 配合宽高补偿使卡片仍填满格子。
const FONT_ZOOM: Record<Exclude<FontScaleTier, 'standard'>, number> = { small: 0.9, large: 1.1 }
// 内边距档：紧凑与宽松取固定值，标准交给平台外壳的 clamp 规则。
const PADDING_VALUE: Record<Exclude<PaddingTier, 'standard'>, string> = { compact: '8px 12px', wide: '20px 24px' }

const HEX_COLOR = /^#[0-9a-f]{6}$/i

export function validAppearanceColor(value: string): boolean {
  return HEX_COLOR.test(value)
}

// 校验并规范化草稿里的外观设置：等于默认值的键不随卡保存，与后端 normalize 一致。
export function buildAppearance(input: CardAppearance): { appearance: CardAppearance } | { error: string } {
  const appearance: CardAppearance = {}
  if (input.opacity !== undefined) {
    if (typeof input.opacity !== 'number' || input.opacity < CARD_APPEARANCE_LIMITS.minOpacity || input.opacity > 1) {
      return { error: '透明度须在 0.3–1 之间。' }
    }
    if (input.opacity !== 1) appearance.opacity = Math.round(input.opacity * 100) / 100
  }
  if (input.backgroundOpacity !== undefined) {
    if (typeof input.backgroundOpacity !== 'number' || !Number.isFinite(input.backgroundOpacity) || input.backgroundOpacity < 0 || input.backgroundOpacity > 1) {
      return { error: '背景透明度须在 0–1 之间。' }
    }
    if (input.backgroundOpacity !== 1) appearance.backgroundOpacity = Math.round(input.backgroundOpacity * 100) / 100
  }
  if (input.contentScale !== undefined) {
    if (!Number.isInteger(input.contentScale) || input.contentScale < 50 || input.contentScale > 150) return { error: '内容缩放须为 50%–150% 的整数。' }
    if (input.contentScale !== 100) appearance.contentScale = input.contentScale
  }
  for (const key of ['paddingX', 'paddingY'] as const) {
    const value = input[key]
    if (value === undefined) continue
    if (!Number.isInteger(value) || value < 0 || value > CARD_APPEARANCE_LIMITS.maxPadding) return { error: '内边距须为 0–64px 的整数。' }
    appearance[key] = value
  }
  if (input.fontScale !== undefined && input.fontScale !== 'standard') {
    if (!(input.fontScale in FONT_ZOOM)) return { error: '内容缩放请从档位中选择。' }
    appearance.fontScale = input.fontScale
  }
  if (input.padding !== undefined && input.padding !== 'standard') {
    if (!(input.padding in PADDING_VALUE)) return { error: '内边距请从档位中选择。' }
    appearance.padding = input.padding
  }
  if (input.background !== undefined && input.background !== '') {
    if (!validAppearanceColor(input.background)) return { error: '背景色须为 #rrggbb 格式。' }
    appearance.background = input.background.toLowerCase()
  }
  const border = input.border
  if (border !== undefined && border !== null && typeof border === 'object') {
    const normalized: NonNullable<CardAppearance['border']> = {}
    if (border.color !== undefined && border.color !== '') {
      if (!validAppearanceColor(border.color)) return { error: '边框颜色须为 #rrggbb 格式。' }
      normalized.color = border.color.toLowerCase()
    }
    if (border.width !== undefined) {
      if (!Number.isInteger(border.width) || border.width < 0 || border.width > CARD_APPEARANCE_LIMITS.maxBorderWidth) {
        return { error: `边框宽度须在 0–${CARD_APPEARANCE_LIMITS.maxBorderWidth}px 之间。` }
      }
      normalized.width = border.width
    }
    if (border.radius !== undefined) {
      if (!Number.isInteger(border.radius) || border.radius < 0 || border.radius > CARD_APPEARANCE_LIMITS.maxBorderRadius) {
        return { error: `边框圆角须在 0–${CARD_APPEARANCE_LIMITS.maxBorderRadius}px 之间。` }
      }
      normalized.radius = border.radius
    }
    if (Object.keys(normalized).length > 0) appearance.border = normalized
  }
  return { appearance }
}

// 与后端 normalize 同规则：缺省键与默认值不产生任何样式；返回值直接绑定到卡片元素上。
export function appearanceInlineStyle(appearance: CardAppearance | undefined): Record<string, string> {
  if (!appearance) return {}
  const style: Record<string, string> = {}
  if (typeof appearance.opacity === 'number' && appearance.opacity !== 1) style.opacity = String(appearance.opacity)
  const zoom = appearance.contentScale !== undefined ? appearance.contentScale / 100
    : appearance.fontScale && appearance.fontScale !== 'standard' ? FONT_ZOOM[appearance.fontScale] : 1
  if (zoom !== 1) {
    // zoom 改变布局坐标系，反向缩放宽高让卡片在格子里的占位不变。
    style.zoom = String(zoom)
    style.width = `${100 / zoom}%`
    style.height = `${100 / zoom}%`
  }
  if (appearance.padding && appearance.padding !== 'standard') style.padding = PADDING_VALUE[appearance.padding]
  if (appearance.paddingX !== undefined) { style.paddingLeft = `${appearance.paddingX}px`; style.paddingRight = `${appearance.paddingX}px` }
  if (appearance.paddingY !== undefined) { style.paddingTop = `${appearance.paddingY}px`; style.paddingBottom = `${appearance.paddingY}px` }
  if (appearance.background) style['--tile-background'] = appearance.background
  if (typeof appearance.backgroundOpacity === 'number') style['--tile-background-opacity'] = String(appearance.backgroundOpacity)
  const border = appearance.border
  if (border) {
    if (border.color) style.borderColor = border.color
    if (border.width !== undefined) style.borderWidth = `${border.width}px`
    if (border.radius !== undefined) style.borderRadius = `${border.radius}px`
  }
  return style
}
