// 与 IconSprite 中的符号一一对应；名称在这里收窄类型，模板里写错图标名会在构建时报错。
export const iconNames = [
  'grid', 'search', 'external', 'link', 'sliders', 'list', 'user', 'arrow', 'back', 'add', 'move', 'resize',
  'monitor', 'more', 'shield', 'clock', 'weather',
] as const

export type IconName = typeof iconNames[number]

/** 组件定义自带的图标名若不在符号表里，退回中性的网格符号，避免 <use> 引用不到内容。 */
export function typeIcon(icon: string | undefined): IconName {
  return iconNames.includes(icon as IconName) ? (icon as IconName) : 'grid'
}
