import { describe, expect, it } from 'vitest'
import { h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import type { CardTemplate } from '../app/api'
import ClockCardEditor from './ClockCardEditor.vue'

const definition: CardTemplate = {
  type: 'clock', releaseVersion: '1.0.0', configVersion: 1, name: '时钟', description: '', icon: 'clock',
  styles: [
    { id: 'analog', label: '经典指针' }, { id: 'digital', label: '轻盈数字' },
    { id: 'world', label: '世界时钟' }, { id: 'flip', label: '翻页数字' },
    { id: 'calendar', label: '日历时钟' }, { id: 'aurora', label: '极光时刻' },
  ],
  defaultStyle: 'digital', defaultSize: { w: 6, h: 4 }, minSize: { w: 4, h: 2 },
}

describe('时钟类型配置', () => {
  it.each(['digital', 'world', 'analog'])('按 %s 类型显示对应设置', async style => {
    const html = await renderToString(h(ClockCardEditor, {
      definition, initial: { title: '时钟', style, config: {} },
      disabled: false, stale: false, formId: 'clock-form',
    }))
    expect(html).toContain('更换款式')
    for (const option of definition.styles) expect(html).toContain(option.label)
    expect(html).toContain(style === 'world' ? '世界城市' : style === 'analog' ? '经典指针没有额外设置项' : '时间格式')
  })
})
