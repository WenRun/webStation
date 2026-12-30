import type { GridRect } from '../app/api'

export interface DragGeometry {
  bounds: Pick<DOMRect, 'left' | 'top'>
  scale: number
  stepX: number
  stepY: number
}

// 指针和包围盒使用屏幕像素，网格坐标使用未缩放的步长。滚动后以新的包围盒补偿位移。
export function snapDragRect(kind: 'add' | 'move' | 'resize', rect: GridRect,
  origin: { x: number; y: number; gridLeft: number; gridTop: number }, pointer: { x: number; y: number }, m: DragGeometry): GridRect {
  const dx = Math.round((pointer.x - origin.x + origin.gridLeft - m.bounds.left) / (m.scale * m.stepX))
  const dy = Math.round((pointer.y - origin.y + origin.gridTop - m.bounds.top) / (m.scale * m.stepY))
  if (kind === 'add') return { ...rect, x: Math.floor((pointer.x - m.bounds.left) / (m.scale * m.stepX)),
    y: Math.floor((pointer.y - m.bounds.top) / (m.scale * m.stepY)) }
  if (kind === 'move') return { ...rect, x: rect.x + dx, y: rect.y + dy }
  return { ...rect, w: rect.w + dx, h: rect.h + dy }
}
