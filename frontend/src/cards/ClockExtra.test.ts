import { describe, expect, it } from 'vitest'
import { h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import ClockExtra from './ClockExtra.vue'
import { buildClockDraft } from './clockDraft'
import { filaments, glyphs } from './clockGlyphs'

describe('新增时钟类型', () => {
  it.each([['clear', 'local-date'], ['rings', 'orbit-track'], ['nixie', 'filament'], ['matrix', 'led-board']])(
    '%s 渲染对应图形并保存类型', async (variant, marker) => {
      const html = await renderToString(h(ClockExtra, {
        variant, now: new Date(2024, 1, 29, 23, 59, 58), dateLabel: '2月29日　星期四',
      }))
      expect(html).toContain(marker)
      expect(buildClockDraft({ title: '时钟', style: variant, format: '12', cities: [] }))
        .toEqual({ draft: { title: '时钟', style: variant, config: {} } })
    },
  )
  it('辉光管和点阵各有十个数字字形', () => {
    expect(filaments).toHaveLength(10)
    expect(glyphs).toHaveLength(10)
  })
})
