import type { CardDraft, CardTemplate, GridPosition, GridRect } from '../app/api'

export function matchesTemplate(template: CardTemplate, query: string) {
  return [template.name, template.category, template.description, template.templateId]
    .some(text => text?.toLowerCase().includes(query.trim().toLowerCase()))
}

export function instanceLabel(group: CardTemplate | undefined, card: { type: string; style: string }) {
  return group?.styles.find(s => s.id === card.style && s.minSize)?.label ?? group?.name ?? card.type
}

export function initialDraft(template: CardTemplate): CardDraft {
  return {
    title: template.type === 'link' ? '' : template.name, style: template.defaultStyle,
    config: { ...template.defaultConfig }, appearance: { ...template.defaultAppearance },
  }
}

/** 分类只用于筛选和识别历史卡片。合并所有款式的代码尺寸，不把 installed 当成上架目录。 */
export function knownTemplates(listed: readonly CardTemplate[], ...known: (readonly CardTemplate[])[]) {
  const byType = new Map<string, CardTemplate>()
  for (const entries of [...known, listed]) for (const template of entries) {
    const previous = byType.get(template.type)
    if (!template.category || template.templateId === template.type) {
      byType.set(template.type, template)
      continue
    }
    const variants = new Map(previous?.styles.map(option => [option.id, option]))
    for (const style of template.styles) variants.set(style.id, { ...style, label: template.styles.length === 1 ? template.name : style.label })
    byType.set(template.type, { ...template, name: template.category, styles: [...variants.values()] })
  }
  return [...byType.values()]
}

/** 仅提供上架的切换目标。已保存的原款即使下架也可保留或撤销尚未保存的换款。 */
export function forInstance(base: CardTemplate, listed: readonly CardTemplate[], style: string,
                            original?: string, position?: GridPosition, saved?: GridPosition): CardTemplate {
  const options = new Set(listed.filter(t => t.type === base.type).flatMap(t => t.styles.map(s => s.id)))
  const current = base.styles.find(s => s.id === style)
  const minimum = current?.minSize ?? base.minSize
  const minSize = saved && style === original
    ? { w: Math.min(minimum.w, saved.w), h: Math.min(minimum.h, saved.h) } : minimum
  const styles = base.styles.filter(s => s.id === style || s.id === original || options.has(s.id))
    .map(s => {
      const target = s.id === original && saved && s.minSize
        ? { w: Math.min(s.minSize.w, saved.w), h: Math.min(s.minSize.h, saved.h) } : s.minSize
      const tooSmall = !!position && !!target && (position.w < target.w || position.h < target.h)
      return { ...s, disabled: s.id !== style && tooSmall }
    })
  return { ...base, styles, minSize, defaultSize: current?.defaultSize ?? base.defaultSize }
}

export function existingPlacementSize(saved: GridPosition | undefined, installed: CardTemplate | undefined,
                                      definition: CardTemplate, style?: string): Pick<GridRect, 'w' | 'h'> {
  // 有独立尺寸时优先采用插件声明的款式尺寸，避免管理员改动新建默认值后影响历史卡片。
  const code = (installed ?? definition).styles.find(s => s.id === style)?.defaultSize
  const size = saved ?? code ?? installed?.defaultSize ?? definition.minSize
  return { w: Math.max(size.w, definition.minSize.w), h: Math.max(size.h, definition.minSize.h) }
}
