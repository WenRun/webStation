<script setup lang="ts">
defineProps<{ title: string; lead?: string }>()
</script>

<template>
  <!-- 后台页标题：左侧标题与说明，右侧放本页的主要操作。 -->
  <header class="page-heading">
    <div>
      <h1>{{ title }}</h1>
      <p v-if="lead" class="lead">{{ lead }}</p>
    </div>
    <div v-if="$slots.actions" class="inline action-group"><slot name="actions" /></div>
  </header>
</template>
