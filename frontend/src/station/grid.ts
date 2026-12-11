import type { GridPosition, GridRect } from '../app/api'

export const COLUMNS = 24
export const MAX_ROWS = 2400

export function readingOrder(a: GridPosition, b: GridPosition) {
  return a.y - b.y || a.x - b.x || a.cardId.localeCompare(b.cardId)
}

export function gridStyle(rect: GridRect) {
  // 只把服务端或前端校验过的整数转成布局变量，样式和颜色仍由共享 CSS 决定。
  return { '--grid-x': rect.x + 1, '--grid-y': rect.y + 1, '--grid-w': rect.w, '--grid-h': rect.h,
    '--tablet-w': Math.max(1, Math.ceil(rect.w / 2)), '--phone-w': rect.w >= 12 ? 2 : 1 }
}
