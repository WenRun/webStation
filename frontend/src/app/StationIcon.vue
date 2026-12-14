<script setup lang="ts">
import type { IconName } from './icons'

// 装饰性图标：名称只用于引用符号表，不会输出用户内容。
defineProps<{ name: IconName }>()
</script>

<template>
  <svg class="ico" aria-hidden="true"><use :href="`#icon-${name}`" /></svg>
</template>
