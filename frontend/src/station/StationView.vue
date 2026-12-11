<script setup lang="ts">
import StationHeader from './StationHeader.vue'

defineProps<{ siteName: string; pending: boolean }>()
</script>

<template>
  <div class="page-width">
    <StationHeader :name="siteName" navigation />
    <!-- P1.3 由同一展示区域承载已保存布局和草稿预览。 -->
    <main id="main-content" tabindex="-1" aria-label="导航" :aria-busy="pending">
      <slot />
    </main>
  </div>
</template>
