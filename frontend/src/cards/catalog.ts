import type { CardTemplate, GridPosition, GridRect } from '../app/api'

/** 已上架目录与本人已有实例的代码定义分开；后者不能作为新增入口。 */
export function knownTemplates(listed: readonly CardTemplate[], ...known: (readonly CardTemplate[])[]) {
  const byType = new Map<string, CardTemplate>()
  for (const entries of [...known, listed]) for (const template of entries) byType.set(template.type, template)
  return [...byType.values()]
}

export function existingPlacementSize(saved: GridPosition | undefined, installed: CardTemplate | undefined,
                                      definition: CardTemplate): Pick<GridRect, 'w' | 'h'> {
  if (saved) return { w: saved.w, h: saved.h }
  // 重新摆放不是新建；没有保存位置时用已安装的代码尺寸，不用运营覆盖。
  return installed?.defaultSize ?? definition.minSize
}
