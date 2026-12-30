import { describe, expect, it } from 'vitest'
import { h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { cardEditor } from '../cards/registry'
import CardInspector from './CardInspector.vue'
import type { CardTemplate, GridPosition, PersonalLayout, SavedCard } from '../app/api'
import { changed, compareDraft, draftFrom, saveBody, savedSnapshot } from './draft'
import { firstSlot, placementProblem } from './geometry'

const template: CardTemplate = { type: 'link', releaseVersion: '1.0.0', configVersion: 1, name: '链接', description: '', icon: 'link',
  styles: [{ id: 'light', label: '浅色' }], defaultStyle: 'light', defaultSize: { w: 6, h: 1 }, minSize: { w: 4, h: 1 } }
const card = (id: string, title = id): SavedCard => ({ id, title, type: 'link', style: 'light', config: { wanUrl: 'https://example.test/' },
  configVersion: 1, isPublic: false })
const pos = (cardId: string, x: number, y = 0, w = 6, h = 1): GridPosition => ({ cardId, x, y, w, h })
const a = card('a'), b = card('b')
const base: PersonalLayout = { siteName: 'fixture', clientNetwork: 'unknown', canPublish: false, viewer: { username: 'Fixture' }, revision: 3, maxRows: 2400,
  cards: [a, b], layout: { columns: 24, items: [pos('a', 0), pos('b', 12)] } }

function remote(items: GridPosition[], cards = [a, b]): PersonalLayout {
  return { ...base, revision: 4, layout: { columns: 24, items }, cards }
}

describe('24-column placement', () => {
  it('permits touching borders and ignores the card being changed', () => {
    expect(placementProblem(pos('b', 6), template.minSize, [pos('a', 0)])).toBe('')
    expect(placementProblem(pos('a', 1), template.minSize, [pos('a', 0)], 'a')).toBe('')
    expect(placementProblem(pos('b', 5, 1), template.minSize, [pos('a', 0, 0, 6, 2)])).toContain('重叠')
  })

  it('rejects fractions, bounds and dimensions smaller than the plugin minimum', () => {
    for (const item of [pos('a', 1.2), pos('a', 19), pos('a', -1), pos('a', 0, 2399, 6, 2), pos('a', 999999999)]) {
      expect(placementProblem(item, template.minSize, [])).toContain('画布范围')
    }
    expect(placementProblem(pos('a', 0, 0, 3), template.minSize, [])).toContain('至少')
    expect(placementProblem(pos('a', 20, 2399, 4), template.minSize, [])).toBe('')
  })

  it('chooses the first free rectangular region without reordering or pushing', () => {
    const items = [pos('a', 0, 0, 24, 1), pos('b', 6, 2)]
    expect(firstSlot({ w: 6, h: 2 }, items, 4)).toEqual({ x: 0, y: 1, w: 6, h: 2 })
    expect(firstSlot({ w: 24, h: 2 }, items, 3)).toBeUndefined()
    expect(items[1]).toEqual(pos('b', 6, 2))
  })
})

describe('shared card inspector', () => {
  it.each(['link', 'clock', 'search'])('renders the two fixed tabs for %s in both workspaces', async type => {
    for (const guest of [false, true]) {
      const html = await renderToString(h(CardInspector, {
        guest, disabled: false, template: { ...template, type }, editor: cardEditor(type),
        card: { ...a, type, appearance: { background: '#ffeedd' } },
      }))
      expect(html.match(/role="tab"/g)).toHaveLength(2)
      expect(html).not.toContain("inspector-title")
      expect(html).toMatch(/aria-selected="true"[^>]*>配置<\/button>/)
      expect(html).toMatch(/aria-selected="false"[^>]*>样式<\/button>/)
      expect(html).toContain('id="inspector-card-form"')
      expect(html).toContain('value="#ffeedd"')
      expect(html).not.toContain('应用到草稿')
    }
  })
})

describe('personal layout draft', () => {
  it('keeps temporary cards local and sends edits and moves in one complete save', () => {
    const added = card('tmp-1', '新卡')
    const draft = { items: [pos('tmp-1', 6), pos('a', 1, 0, 5)], cards: [{ ...a, title: '新名称' }, b, added] }
    expect(changed(base, draftFrom(base))).toBe(false)
    expect(changed(base, draft)).toBe(true)
    expect(saveBody(base, draft)).toEqual({ baseRevision: 3,
      items: [{ cardId: 'a', x: 1, y: 0, w: 5, h: 1 }, { clientId: 'tmp-1', x: 6, y: 0, w: 6, h: 1 }],
      newCards: [{ clientId: 'tmp-1', type: 'link', title: '新卡', style: 'light', config: added.config }],
      cardUpdates: [{ cardId: 'a', title: '新名称', style: 'light', config: a.config }],
    })
    const saved = savedSnapshot(base, draft, { revision: 4, newCardIds: { 'tmp-1': 'server-id' } })
    expect(saved.cards.map(card => card.id)).toEqual(['a', 'b', 'server-id'])
    expect(saved.layout.items.map(item => item.cardId)).toEqual(['server-id', 'a'])
    expect(saved.revision).toBe(4)
  })

  it('keeps overrides per instance and explicitly clears saved styles without changing card data', () => {
    const appearance = { background: '#ffeedd', border: { radius: 0 } }
    const styled = { ...base, cards: [{ ...a, appearance }, b] }
    expect(saveBody(base, draftFrom(styled)).cardUpdates).toEqual([
      { cardId: a.id, title: a.title, style: a.style, config: a.config, appearance },
    ])
    const reset = { ...draftFrom(base), cards: [{ ...a, appearance: {} }, b] }
    expect(changed(base, reset)).toBe(false)
    expect(saveBody(styled, reset).cardUpdates).toEqual([
      { cardId: a.id, title: a.title, style: a.style, config: a.config, appearance: {} },
    ])
  })

  it('never sends a legacy public flag even when editing an existing card', () => {
    const draft = { ...draftFrom(base), cards: [{ ...a, isPublic: true, title: 'changed' }, b] }
    expect(saveBody(base, draft).cardUpdates[0]).not.toHaveProperty('isPublic')
  })

  it('removes guest instances on merge but never silently discards a concurrent edit', () => {
    const mine = { items: [pos('b', 12)], cards: [b] }
    const merged = compareDraft(base, mine, remote([pos('a', 0), pos('b', 13)]), [template]).merged!
    expect(merged.cards).toEqual([b])
    expect(merged.items).toEqual([pos('b', 13)])
    expect(compareDraft(base, mine, remote(base.layout.items, [card('a', 'edit'), b]), [template]).merged).toBeUndefined()
  })

  it('rebases a local move without overwriting another device’s edits or its new cards', () => {
    const mine = { cards: [a, b], items: [pos('a', 1), pos('b', 12)] }
    const latest = remote([pos('a', 0), pos('b', 13), pos('c', 0, 1)], [{ ...a, title: '新资料' }, b, card('c')])
    const review = compareDraft(base, mine, latest, [template])
    expect(review.conflicts).toEqual([])
    expect(review.differences.map(entry => entry.id)).toEqual(['a', 'b', 'c'])
    expect(review.merged?.items).toEqual([pos('a', 1), pos('b', 13), pos('c', 0, 1)])
    expect(saveBody(latest, review.merged!).cardUpdates).toEqual([])
  })

  it('refuses to erase other moves, fit overlapping drafts, or recreate a deleted card', () => {
    const mine = { cards: [a, b], items: [pos('a', 6), pos('b', 12)] }
    expect(compareDraft(base, mine, remote([pos('a', 1), pos('b', 12)]), [template]).merged).toBeUndefined()
    expect(compareDraft(base, mine, remote([pos('a', 0), pos('b', 6)]), [template]).conflicts[0]).toContain('重叠')
    expect(compareDraft(base, mine, remote([pos('b', 12)], [b]), [template]).conflicts[0]).toContain('删除')
    const clean = compareDraft(base, draftFrom(base), remote([pos('b', 12)], [b]), [template])
    expect(clean.merged?.cards).toEqual([b])
  })
})
