<script setup lang="ts">
defineProps<{ name: string; navigation?: boolean }>()
</script>

<template>
  <header class="station-header">
    <RouterLink class="station-brand" to="/">
      <img src="/favicon.svg" alt="" width="32" height="32" />
      <span>{{ name }}</span>
    </RouterLink>
    <div v-if="navigation" class="station-actions">
      <span class="network-label" aria-label="当前网络：外网">外网</span>
      <RouterLink class="outline-link" to="/login">登录</RouterLink>
    </div>
    <nav v-else class="station-actions" aria-label="站点信息">
      <RouterLink to="/help">帮助</RouterLink>
      <RouterLink to="/privacy">隐私</RouterLink>
    </nav>
  </header>
</template>
