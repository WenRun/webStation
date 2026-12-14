<script setup lang="ts">
import SiteBrand from '../app/SiteBrand.vue'
import '../styles/public.css'

// 公开页面不读取登录会话；站点名称和 Logo 由使用方从公开接口取回后传入。
defineProps<{ name: string; logoUrl?: string | null }>()
</script>

<template>
  <div class="public-site-page">
    <header class="public-header">
      <SiteBrand :name="name" :logo-url="logoUrl" />
      <nav class="inline public-links" aria-label="站点信息">
        <RouterLink to="/">导航首页</RouterLink>
        <RouterLink to="/help">帮助</RouterLink>
        <RouterLink to="/privacy">隐私</RouterLink>
      </nav>
    </header>
    <main id="main-content" class="public-main" tabindex="-1"><slot /></main>
  </div>
</template>
