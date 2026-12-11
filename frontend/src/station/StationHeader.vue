<script setup lang="ts">
import type { SessionViewer } from '../app/api'

defineProps<{ name: string; navigation?: boolean; viewer?: SessionViewer; signingOut?: boolean }>()
defineEmits<{ logout: [] }>()
</script>

<template>
  <header class="station-header">
    <RouterLink class="station-brand" to="/">
      <img src="/favicon.svg" alt="" width="32" height="32" />
      <span>{{ name }}</span>
    </RouterLink>
    <div v-if="navigation" class="station-actions">
      <span class="network-label" aria-label="当前网络：外网">外网</span>
      <template v-if="viewer">
        <RouterLink class="account-entry" to="/workspace" aria-label="进入个人后台">{{ viewer.username }}</RouterLink>
        <button class="outline-link" type="button" :disabled="signingOut" @click="$emit('logout')">退出登录</button>
      </template>
      <RouterLink v-else class="outline-link" to="/login">登录</RouterLink>
    </div>
    <nav v-else class="station-actions" aria-label="站点信息">
      <RouterLink to="/help">帮助</RouterLink>
      <RouterLink to="/privacy">隐私</RouterLink>
    </nav>
  </header>
</template>
