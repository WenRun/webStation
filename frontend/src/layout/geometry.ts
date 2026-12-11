import type { CardTemplate, GridPosition, GridRect } from '../app/api'
import { COLUMNS, MAX_ROWS } from '../station/grid'

type Size = CardTemplate['minSize']

export const inBounds = ({ x, y, w, h }: GridRect, rows = MAX_ROWS) =>
  [x, y, w, h].every(Number.isSafeInteger) && w > 0 && h > 0 && x >= 0 && y >= 0
  && x <= COLUMNS - w && y <= rows - h

export const overlaps = (a: GridRect, b: GridRect) =>
  a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h

export function placementProblem(rect: GridRect, minimum: Size, items: readonly GridPosition[], except?: string, rows = MAX_ROWS) {
  if (!inBounds(rect, rows)) return '位置或尺寸超出 24 列画布范围。'
  if (rect.w < minimum.w || rect.h < minimum.h) return `卡片至少需要 ${minimum.w} 列 × ${minimum.h} 行。`
  if (items.some(item => item.cardId !== except && overlaps(rect, item))) return '此处与其他卡片重叠，不会移动其他卡片。'
  return ''
}

export function firstSlot(size: Size, items: readonly GridPosition[], rows = MAX_ROWS): GridRect | undefined {
  if (!inBounds({ x: 0, y: 0, ...size }, rows)) return undefined
  // 每行只保存 24 位占用，最多扫描 2400 行；不创建节点或推移已有卡片。
  const occupied = new Uint32Array(rows)
  for (const item of items) {
    const mask = ((1 << item.w) - 1) << item.x
    for (let row = item.y; row < item.y + item.h; row++) occupied[row] = occupied[row]! | mask
  }
  for (let y = 0; y <= rows - size.h; y++) {
    let blocked = 0
    for (let row = y; row < y + size.h; row++) blocked |= occupied[row]!
    for (let x = 0; x <= COLUMNS - size.w; x++) {
      if ((blocked & (((1 << size.w) - 1) << x)) === 0) return { x, y, ...size }
    }
  }
  return undefined
}

export function describeRect(rect: GridRect | undefined) {
  return rect ? `第 ${rect.x + 1} 列、第 ${rect.y + 1} 行（${rect.w} × ${rect.h}）` : '未放置'
}
