import type { GridPosition, GridRect } from '../app/api'

export const COLUMNS = 24
export const MAX_ROWS = 2400

export function readingOrder(a: GridPosition, b: GridPosition) {
  return a.y - b.y || a.x - b.x || a.cardId.localeCompare(b.cardId)
}

/** 平板重排为 12 列时桌面宽度折半；单行短卡至少占 4 列，才放得下图标和名称。 */
export function tabletSpan(width: number) {
  return Math.max(4, Math.min(12, Math.ceil(width / 2)))
}

/** 手机两列时，多于一行或桌面宽度不少于一半的卡片独占整行，其余保持一列。 */
export function spansPhone(width: number, height: number) {
  return height > 1 || width >= 12
}

export function gridStyle(rect: GridRect) {
  // 只把服务端或前端校验过的整数转成布局变量，样式和颜色仍由共享 CSS 决定。
  return { '--grid-x': rect.x + 1, '--grid-y': rect.y + 1, '--grid-w': rect.w, '--grid-h': rect.h,
    '--tablet-w': tabletSpan(rect.w) }
}
