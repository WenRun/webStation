<script setup lang="ts">
import StationHeader from './StationHeader.vue'
import type { SessionViewer } from '../app/api'

defineProps<{ siteName: string; pending: boolean; viewer?: SessionViewer; signingOut?: boolean }>()
defineEmits<{ logout: [] }>()
</script>

<template>
  <div class="page-width">
    <StationHeader :name="siteName" :viewer="viewer" :signing-out="signingOut" navigation @logout="$emit('logout')" />
    <!-- P1.3 由同一展示区域承载已保存布局和草稿预览。 -->
    <main id="main-content" tabindex="-1" aria-label="导航" :aria-busy="pending">
      <slot />
    </main>
  </div>
</template>
