import { reactive } from 'vue'

export const TOAST_MS = 3500

/** 当前轻提示；id 每次递增，重复的相同文案也会让读屏重新播报。 */
export const toast = reactive({ id: 0, text: '' })

let timer: ReturnType<typeof setTimeout> | undefined

/**
 * 右下角轻提示，3.5 秒后自动消失，同一时刻只保留最新一条。
 * 只用于操作结果的简短反馈；需要用户逐条处理的表单错误仍留在表单旁边。
 */
export function notify(text: string) {
  clearTimeout(timer)
  toast.id += 1
  toast.text = text
  timer = setTimeout(() => { toast.text = '' }, TOAST_MS)
}
