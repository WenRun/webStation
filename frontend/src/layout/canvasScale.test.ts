import { describe, expect, it } from 'vitest'
import { CANVAS_SCALE_MIN, fitScale, homeContentWidth, homeGap, homeRow, virtualShellWidth } from './canvasScale'

describe('canvasScale', () => {
  it('模拟宽度钳制在首页桌面档', () => {
    expect(virtualShellWidth(390)).toBe(1024)
    expect(virtualShellWidth(1440)).toBe(1440)
    expect(virtualShellWidth(1920)).toBe(1600)
  })

  it('行高、间隙与内容宽度与首页公式一致', () => {
    expect(homeGap(1024)).toBeCloseTo(8.704)
    expect(homeGap(1440)).toBe(12) // .85cqi 已超过 12px 上限
    expect(homeGap(800)).toBe(8) // 不足 8px 下限
    expect(homeRow(1024)).toBe(72) // 5.7cqi 不足 72px 下限
    expect(homeRow(1440)).toBeCloseTo(82.08)
    expect(homeRow(1920)).toBe(90) // 5.7cqi 已超过 90px 上限
    expect(homeContentWidth(1440)).toBe(1280)
    expect(homeContentWidth(1024)).toBe(968)
  })

  it('缩放在下限与 1:1 之间取值', () => {
    expect(fitScale(600, 800)).toBe(0.75)
    expect(fitScale(400, 1280)).toBe(CANVAS_SCALE_MIN)
    expect(fitScale(2000, 1280)).toBe(1)
    expect(fitScale(0, 1280)).toBe(1) // 尚未量得板面宽度时先按原尺寸渲染
  })
})
