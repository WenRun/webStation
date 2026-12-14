<script setup lang="ts">
import IconSprite from './app/IconSprite.vue'
import ToastHost from './app/ToastHost.vue'
</script>

<template>
  <IconSprite />
  <a class="skip" href="#main-content">跳转到主要内容</a>
  <RouterView />
  <ToastHost />
</template>
