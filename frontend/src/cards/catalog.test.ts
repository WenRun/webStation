import { describe, expect, it } from 'vitest'
import type { CardTemplate } from '../app/api'
import { existingPlacementSize, forInstance, initialDraft, knownTemplates, matchesTemplate } from './catalog'

const link: CardTemplate = { type: 'link', releaseVersion: '1.0.0', configVersion: 1, name: '链接', description: '链接卡片', icon: 'link',
  styles: [{ id: 'light', label: '浅色' }], defaultStyle: 'light', defaultSize: { w: 6, h: 1 }, minSize: { w: 4, h: 1 } }

describe('template selection and existing cards', () => {
  it('keeps installed definitions when the creation list is empty', () => {
    expect(knownTemplates([], [link])).toEqual([link])
    const relisted = { ...link, name: '运营名称' }
    expect(knownTemplates([relisted], [link])).toEqual([relisted])
  })

  it('does not use an edited default size when placing an existing card', () => {
    const active = { ...link, defaultSize: { w: 12, h: 2 } }
    expect(existingPlacementSize(undefined, link, active)).toEqual(link.defaultSize)
    expect(existingPlacementSize({ cardId: 'x', x: 0, y: 0, w: 8, h: 3 }, link, active)).toEqual({ w: 8, h: 3 })
  })
})

describe('独立款式模板', () => {
  const world = { ...link, type: 'clock', category: '时钟', name: '跨时区', templateId: 'clock.world', defaultStyle: 'world',
    styles: [{ id: 'world', label: '世界时钟', minSize: { w: 6, h: 2 }, defaultSize: { w: 9, h: 4 } }],
    minSize: { w: 6, h: 2 }, defaultSize: { w: 12, h: 4 }, defaultConfig: { cities: ['london'] }, defaultAppearance: { opacity: 0.8 } }
  const clear = { ...world, templateId: 'clock.clear', name: '极简透明', defaultStyle: 'clear',
    styles: [{ id: 'clear', label: '极简透明', minSize: { w: 4, h: 1 }, defaultSize: { w: 5, h: 1 } }] }
  const position = { cardId: 'one', x: 0, y: 0, w: 5, h: 1 }
  const group = knownTemplates([clear, world])[0]!

  it('保留分类与每款的运营名称，支持按分类和模板键检索', () => {
    expect(group.name).toBe('时钟')
    expect(group.styles.map(s => s.label)).toEqual(['极简透明', '跨时区'])
    expect(matchesTemplate(world, ' CLOCK.WORLD ')).toBe(true)
    expect(matchesTemplate(world, '时钟')).toBe(true)
    expect(matchesTemplate(world, '天气')).toBe(false)
  })

  it('只允许切到已上架款式，原款下架后仍可编辑', () => {
    expect(forInstance(group, [clear], 'clear', 'clear').styles.map(s => s.id)).toEqual(['clear'])
    expect(forInstance(group, [clear], 'world', 'world').styles.map(s => s.id)).toEqual(['clear', 'world'])
  })

  it('区分新卡尺寸、历史小卡与换款最小尺寸', () => {
    expect(forInstance(group, [world], 'clear', 'clear', position).styles[1]?.disabled).toBe(true)
    expect(forInstance(group, [world], 'world', 'world', position, position).minSize).toEqual({ w: 5, h: 1 })
    expect(existingPlacementSize(undefined, group, world, 'world')).toEqual({ w: 9, h: 4 })
    expect(initialDraft(world)).toEqual({ title: '跨时区', style: 'world', config: { cities: ['london'] }, appearance: { opacity: 0.8 } })
  })
})
