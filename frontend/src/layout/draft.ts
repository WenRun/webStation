import type { CardDraft, CardTemplate, GridPosition, LayoutSave, LayoutSaved, PersonalLayout, SavedCard } from '../app/api'
import { readingOrder } from '../station/grid'
import { describeRect, placementProblem } from './geometry'

export interface LayoutDraft {
  items: GridPosition[]
  cards: SavedCard[]
}

export const draftFrom = (base: PersonalLayout): LayoutDraft => ({ items: base.layout.items, cards: base.cards })
const byId = (cards: SavedCard[]) => new Map(cards.map(card => [card.id, card]))
const positions = (items: GridPosition[]) => new Map(items.map(item => [item.cardId, item]))

function details({ title, style, config, appearance }: SavedCard): CardDraft {
  return { title, style, config, ...(appearance ? { appearance } : {}) }
}

function stableJson(value: unknown) {
  return JSON.stringify(value, (_key, entry: unknown) => entry && typeof entry === 'object' && !Array.isArray(entry)
    ? Object.fromEntries(Object.entries(entry).sort(([a], [b]) => a.localeCompare(b))) : entry)
}

const sameContent = (a: SavedCard, b: SavedCard) => a.title === b.title && a.style === b.style
  && stableJson(a.config) === stableJson(b.config)
  && stableJson(a.appearance ?? null) === stableJson(b.appearance ?? null)
const sameDetails = (a: SavedCard, b: SavedCard) => a.isPublic === b.isPublic && sameContent(a, b)

function samePosition(a?: GridPosition, b?: GridPosition) {
  return a === b || (!!a && !!b && a.x === b.x && a.y === b.y && a.w === b.w && a.h === b.h)
}

export function changed(base: PersonalLayout, draft: LayoutDraft) {
  const originalPositions = positions(base.layout.items)
  if (draft.items.length !== originalPositions.size || draft.items.some(item => !samePosition(item, originalPositions.get(item.cardId)))) return true
  const initial = byId(base.cards)
  return draft.cards.length !== initial.size || draft.cards.some(card => {
    const before = initial.get(card.id)
    return !before || !sameDetails(before, card)
  })
}

export function saveBody(base: PersonalLayout, draft: LayoutDraft): LayoutSave {
  const initial = byId(base.cards)
  const used = positions(draft.items)
  return {
    baseRevision: base.revision,
    items: [...draft.items].sort(readingOrder).map(({ cardId, ...rect }) => ({
      ...rect, ...(initial.has(cardId) ? { cardId } : { clientId: cardId }),
    })),
    // 新建一律私有：newCards 不携带公开字段；外观定制随 details 一起提交。
    newCards: draft.cards.filter(card => !initial.has(card.id) && used.has(card.id))
      .map(card => ({ clientId: card.id, type: card.type, ...details(card) })),
    cardUpdates: draft.cards.flatMap(card => {
      const before = initial.get(card.id)
      if (!before || sameDetails(before, card)) return []
      return [{ cardId: card.id,
        ...(sameContent(before, card) ? {} : details(card)),
        ...(before.isPublic !== card.isPublic ? { isPublic: card.isPublic } : {}),
      }]
    }),
  }
}

export function savedSnapshot(base: PersonalLayout, draft: LayoutDraft, saved: LayoutSaved): PersonalLayout {
  const realId = (id: string) => Object.hasOwn(saved.newCardIds, id) ? saved.newCardIds[id]! : id
  return {
    ...base, revision: saved.revision,
    layout: { columns: 24, items: draft.items.map(item => ({ ...item, cardId: realId(item.cardId) })) },
    cards: draft.cards.map(card => ({ ...card, id: realId(card.id) })),
  }
}

export interface LayoutReview {
  differences: { id: string; title: string; note: string }[]
  conflicts: string[]
  merged?: LayoutDraft
}

export function compareDraft(base: PersonalLayout, draft: LayoutDraft, latest: PersonalLayout,
                             templates: readonly CardTemplate[]): LayoutReview {
  const beforeCards = byId(base.cards), myCards = byId(draft.cards), theirCards = byId(latest.cards)
  const before = positions(base.layout.items), mine = positions(draft.items), theirs = positions(latest.layout.items)
  const mergedCards = new Map(theirCards), merged = new Map(theirs)
  const differences: LayoutReview['differences'] = []
  const conflicts: string[] = []
  if (!latest.canPublish && draft.cards.some(card => card.isPublic !== (beforeCards.get(card.id)?.isPublic ?? false))) {
    conflicts.push('此工作区的发布权限已变更，不能重放草稿中的公开设置。')
  }
  for (const [id, oldCard] of beforeCards) {
    const oldPos = before.get(id), myPos = mine.get(id), theirPos = theirs.get(id)
    const myCard = myCards.get(id), theirCard = theirCards.get(id)
    const movedHere = !samePosition(oldPos, myPos), movedThere = !samePosition(oldPos, theirPos)
    const editedHere = !!myCard && !sameDetails(oldCard, myCard), editedThere = !!theirCard && !sameDetails(oldCard, theirCard)
    if (!theirCard) {
      differences.push({ id, title: oldCard.title, note: '已被删除' })
      if (editedHere || (movedHere && myPos)) conflicts.push(`「${oldCard.title}」已被删除，不能重放草稿中对它的修改。`)
      continue
    }
    if (movedThere || editedThere) differences.push({ id, title: theirCard.title,
      note: [movedThere ? `${describeRect(oldPos)} → ${describeRect(theirPos)}` : '',
        sameContent(theirCard, oldCard) ? '' : '卡片资料已更新',
        oldCard.isPublic === theirCard.isPublic ? '' : '公开设置已更新'].filter(Boolean).join('；') })
    // 三方比对只重放本页改过的部分，不能拿草稿整张画布覆盖另一处保存的位置或资料。
    if (movedHere) {
      if (movedThere && !samePosition(myPos, theirPos)) conflicts.push(`「${theirCard.title}」的位置在两处都变了。`)
      else if (myPos) merged.set(id, myPos)
      else merged.delete(id)
    }
    if (editedHere && myCard) {
      if (editedThere && !sameDetails(myCard, theirCard)) conflicts.push(`「${theirCard.title}」的资料在两处都变了。`)
      else mergedCards.set(id, myCard)
    }
  }
  for (const [id, newCard] of theirCards) {
    if (!beforeCards.has(id)) differences.push({ id, title: newCard.title, note: `新增卡片 · ${describeRect(theirs.get(id))}` })
  }
  for (const [id, card] of myCards) {
    if (!beforeCards.has(id) && mine.has(id)) {
      mergedCards.set(id, card)
      merged.set(id, mine.get(id)!)
    }
  }
  const layout = [...merged.values()].sort(readingOrder)
  if (conflicts.length === 0) {
    const accepted: GridPosition[] = []
    for (const item of layout) {
      const card = mergedCards.get(item.cardId)
      const template = templates.find(value => value.type === card?.type)
      const issue = !template ? '找不到对应组件。' : placementProblem(item, template.minSize, accepted, undefined, latest.maxRows)
      if (issue) { conflicts.push(`合并后「${card?.title ?? '卡片'}」无法放置：${issue}`); break }
      accepted.push(item)
    }
  }
  if (mergedCards.size > 1000) conflicts.push('合并后会超出 1000 张卡片上限。')
  return { differences, conflicts, merged: conflicts.length === 0 ? { items: layout, cards: [...mergedCards.values()] } : undefined }
}
