/*
 * 画布近真实渲染的度量换算：把首页（styles/home.css 的 .home-grid）行高、间隙与内容宽度公式
 * 按当前窗口宽度搬进 JS，布局画布据此按首页真实比例排版，再整体缩小适配板面。
 * 这些系数必须与 home.css 的对应变量保持一致，改动任何一边都要同步另一边，否则画布与首页比例出现偏差。
 */

/** 画布模拟的首页外壳宽度范围：下限之内首页保持 24 列桌面档；超过上限后行高与间隙已被首页公式钳住不再变化。 */
export const CANVAS_SHELL_MIN = 1024
export const CANVAS_SHELL_MAX = 1600
/** 板面装不下时缩放的下限；再小就交给画布滚动区横向滚动。 */
export const CANVAS_SCALE_MIN = 0.5

/** 首页外壳的模拟宽度：窗口在桌面档范围内按真实宽度模拟，过窄钳到桌面档下限，过宽按公式封顶处模拟。 */
export function virtualShellWidth(viewportWidth: number): number {
  return Math.min(CANVAS_SHELL_MAX, Math.max(CANVAS_SHELL_MIN, viewportWidth))
}

/** 首页列间隙 clamp(8px, .85cqi, 12px) 的 JS 版。 */
export function homeGap(shellWidth: number): number {
  return Math.min(12, Math.max(8, shellWidth * 0.0085))
}

/** 首页行高 clamp(72px, 5.7cqi, 90px) 的 JS 版。 */
export function homeRow(shellWidth: number): number {
  return Math.min(90, Math.max(72, shellWidth * 0.057))
}

/** 首页网格内容宽度：home-screen 左右各 28px 内边距，内容上限 1280px。 */
export function homeContentWidth(shellWidth: number): number {
  return Math.min(1280, Math.max(0, shellWidth - 56))
}

/** 画布缩放：板面装得下就 1:1，装不下等比缩小，最小缩到 CANVAS_SCALE_MIN，再小由滚动区承接。 */
export function fitScale(availableWidth: number, contentWidth: number): number {
  if (contentWidth <= 0 || availableWidth <= 0) return 1
  return Math.min(1, Math.max(CANVAS_SCALE_MIN, availableWidth / contentWidth))
}
