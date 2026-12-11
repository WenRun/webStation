<script setup lang="ts">
import { useId } from 'vue'

defineProps<{ modelValue: boolean; disabled?: boolean; draft?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
const hint = useId()
</script>

<template>
  <div class="publication-field">
    <label>
      <input type="checkbox" :checked="modelValue" :disabled="disabled" :aria-describedby="hint"
        @change="emit('update:modelValue', ($event.target as HTMLInputElement).checked)" />
      设为公共（访客可见）
    </label>
    <small :id="hint">{{ draft ? '保存布局后生效。' : '仅已放置的卡片会公开。' }}访客可见名称、样式和外网地址，内网地址不公开。</small>
  </div>
</template>

<style scoped>
.publication-field { display: grid; gap: 4px; }
.publication-field label { display: flex; align-items: center; gap: 8px; min-height: 40px; }
.publication-field input[type='checkbox'] { width: 18px; height: 18px; min-height: 0; margin: 0; accent-color: var(--accent); }
.publication-field small { color: #46536a; line-height: 1.5; }
</style>
