<script setup lang="ts">
import type { CardTemplate } from '../app/api'

defineProps<{ styles: CardTemplate['styles']; disabled: boolean }>()
const style = defineModel<string>({ required: true })
</script>

<template>
  <label v-if="styles.length > 1" class="field">更换款式
    <select v-model="style" :disabled="disabled">
      <option v-for="option in styles" :key="option.id" :value="option.id" :disabled="option.disabled">
        {{ option.label }}{{ option.minSize ? ' · 最小 ' + option.minSize.w + '×' + option.minSize.h : '' }}
      </option>
    </select>
    <small v-if="styles.some(s => s.disabled)">请先放大卡片，再切换到需要更多空间的款式。</small>
  </label>
</template>
