import { describe, expect, it } from 'vitest'
import type { CardTemplate } from '../app/api'
import { existingPlacementSize, knownTemplates } from './catalog'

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
