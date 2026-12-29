<script setup lang="ts">
import { computed, useId } from 'vue'

const props = defineProps<{ modelValue: boolean; disabled?: boolean; draft?: boolean; type?: string }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const hint = useId()

// 公开投影随卡片类型不同；链接卡公开外网地址，时钟卡公开世界城市与时间格式，
// 搜索框卡公开所选引擎，其余沿用通用文案。
const projection = computed(() => {
  if (props.type === 'clock') return '访客可见名称、样式、所选世界城市和时间格式。'
  if (props.type === 'search') return '访客可见名称、样式和所选搜索引擎；关键词直接提交给该引擎，不经过本站服务器。'
  return '访客可见名称、样式和外网地址，内网地址不公开。'
})
</script>

<template>
  <label class="visibility-control">
    <input type="checkbox" :checked="modelValue" :disabled="disabled" :aria-describedby="hint"
      @change="emit('update:modelValue', ($event.target as HTMLInputElement).checked)" />
    <span>
      <strong>设为公共（访客可见）</strong>
      <small :id="hint">{{ draft ? '保存布局后生效。' : '仅已放置的卡片会公开。' }}{{ projection }}</small>
    </span>
  </label>
</template>
