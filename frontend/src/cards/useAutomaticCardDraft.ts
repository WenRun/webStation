import { watch, type Ref } from 'vue'
import type { CardDraft } from '../app/api'

// 抽屉只将通过校验的配置写入草稿。无效输入保留在表单，并阻止最终保存。
export function useAutomaticCardDraft(auto: () => boolean | undefined, disabled: () => boolean,
  build: () => { draft: CardDraft } | { error: string }, validation: Ref<string>,
  save: (draft: CardDraft) => void, validity: (valid: boolean) => void) {
  let initialized = false
  watch(build, result => {
    if (!auto() || disabled()) return
    validation.value = 'error' in result ? result.error : ''
    validity('draft' in result)
    if (initialized && 'draft' in result) save(result.draft)
    initialized = true
  }, { immediate: true, deep: true })
}
