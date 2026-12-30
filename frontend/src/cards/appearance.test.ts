import { describe, expect, it } from 'vitest'
import { appearanceInlineStyle, buildAppearance } from './appearance'

describe('卡片外观定制', () => {
  it('默认值不落库，仅保留真正的覆盖', () => {
    expect(buildAppearance({ opacity: 1, fontScale: 'standard', padding: 'standard' })).toEqual({ appearance: {} })
    expect(buildAppearance({ opacity: 0.8, fontScale: 'small', padding: 'compact', background: '#AABBCC' })).toEqual({
      appearance: { opacity: 0.8, fontScale: 'small', padding: 'compact', background: '#aabbcc' },
    })
  })

  it('边框保留 0 值覆盖，空边框对象不落库', () => {
    expect(buildAppearance({ border: { width: 0, radius: 0 } })).toEqual({ appearance: { border: { width: 0, radius: 0 } } })
    expect(buildAppearance({ border: {} })).toEqual({ appearance: {} })
    expect(buildAppearance({ border: { color: '#112233', width: 2, radius: 9 } })).toEqual({
      appearance: { border: { color: '#112233', width: 2, radius: 9 } },
    })
  })

  it('非法值整体拒绝', () => {
    expect(buildAppearance({ contentScale: 49 })).toHaveProperty('error')
    expect(buildAppearance({ paddingX: 65 })).toHaveProperty('error')
    expect(buildAppearance({ paddingY: 1.5 })).toHaveProperty('error')
    expect(buildAppearance({ backgroundOpacity: -0.01 })).toHaveProperty('error')
    expect(buildAppearance({ backgroundOpacity: NaN })).toHaveProperty('error')
    expect(buildAppearance({ opacity: 0.29 })).toHaveProperty('error')
    expect(buildAppearance({ opacity: 1.01 })).toHaveProperty('error')
    expect(buildAppearance({ fontScale: 'huge' as never })).toHaveProperty('error')
    expect(buildAppearance({ padding: 'tight' as never })).toHaveProperty('error')
    expect(buildAppearance({ background: 'aabbcc' })).toHaveProperty('error')
    expect(buildAppearance({ border: { width: 7 } })).toHaveProperty('error')
    expect(buildAppearance({ border: { radius: -1 } })).toHaveProperty('error')
    expect(buildAppearance({ border: { color: '#123' } })).toHaveProperty('error')
  })

  it('内联样式只含覆盖键，缩放档补偿宽高', () => {
    expect(buildAppearance({ contentScale: 100, paddingX: 0, paddingY: 16 })).toEqual({ appearance: { paddingX: 0, paddingY: 16 } })
    expect(appearanceInlineStyle({ contentScale: 125, paddingX: 0, paddingY: 16 })).toEqual({
      zoom: '1.25', width: '80%', height: '80%', paddingLeft: '0px', paddingRight: '0px', paddingTop: '16px', paddingBottom: '16px',
    })
    expect(buildAppearance({ backgroundOpacity: 1 })).toEqual({ appearance: {} })
    expect(buildAppearance({ backgroundOpacity: 0 })).toEqual({ appearance: { backgroundOpacity: 0 } })
    expect(appearanceInlineStyle({ opacity: 0.8, backgroundOpacity: 0.4 })).toEqual({ opacity: '0.8', '--tile-background-opacity': '0.4' })
    expect(appearanceInlineStyle(undefined)).toEqual({})
    expect(appearanceInlineStyle({ opacity: 1, fontScale: 'standard' })).toEqual({})
    expect(appearanceInlineStyle({ opacity: 0.75 })).toEqual({ opacity: '0.75' })
    expect(appearanceInlineStyle({ fontScale: 'large' })).toEqual({ zoom: '1.1', width: `${100 / 1.1}%`, height: `${100 / 1.1}%` })
    expect(appearanceInlineStyle({ padding: 'compact', background: '#ffffff', border: { color: '#000000', width: 2, radius: 0 } })).toEqual({
      padding: '8px 12px',
      '--tile-background': '#ffffff',
      borderColor: '#000000',
      borderWidth: '2px',
      borderRadius: '0px',
    })
  })
})
