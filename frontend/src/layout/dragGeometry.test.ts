import { describe, expect, it } from 'vitest'
import { snapDragRect } from './dragGeometry'

const rect = { x: 2, y: 3, w: 4, h: 2 }
const origin = { x: 100, y: 100, gridLeft: 20, gridTop: 40 }
const metrics = { bounds: { left: 20, top: 40 }, scale: 0.5, stepX: 40, stepY: 100 }

describe('拖拽吸附', () => {
  it('按画布缩放换算屏幕位移', () => {
    expect(snapDragRect('move', rect, origin, { x: 141, y: 151 }, metrics)).toEqual({ ...rect, x: 4, y: 4 })
    expect(snapDragRect('resize', rect, origin, { x: 141, y: 151 }, metrics)).toEqual({ ...rect, w: 6, h: 3 })
  })
  it('滚动后指针静止仍补偿网格位移', () => {
    expect(snapDragRect('move', rect, origin, origin, { ...metrics, bounds: { left: 20, top: -10 } }))
      .toEqual({ ...rect, y: 4 })
  })
  it('新卡按指针所在网格定位', () => {
    expect(snapDragRect('add', rect, origin, { x: 85, y: 146 }, metrics)).toEqual({ ...rect, x: 3, y: 2 })
  })
})
