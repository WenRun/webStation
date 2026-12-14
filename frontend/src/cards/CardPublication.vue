<script setup lang="ts">
import { useId } from 'vue'

defineProps<{ modelValue: boolean; disabled?: boolean; draft?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const hint = useId()
</script>

<template>
  <label class="visibility-control">
    <input type="checkbox" :checked="modelValue" :disabled="disabled" :aria-describedby="hint"
      @change="emit('update:modelValue', ($event.target as HTMLInputElement).checked)" />
    <span>
      <strong>设为公共（访客可见）</strong>
      <small :id="hint">{{ draft ? '保存布局后生效。' : '仅已放置的卡片会公开。' }}访客可见名称、样式和外网地址，内网地址不公开。</small>
    </span>
  </label>
</template>
