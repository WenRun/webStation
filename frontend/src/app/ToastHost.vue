<script setup lang="ts">
import { toast } from './toast'
</script>

<template>
  <div class="toast-region" role="status" aria-live="polite">
    <div v-if="toast.text" :key="toast.id" class="toast">{{ toast.text }}</div>
  </div>
</template>
