<script setup lang="ts">
import { watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, loadSession } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const { value: viewer, error, pending, refresh, clear } = useSessionRead(loadSession)

watchEffect(() => { document.title = `个人后台 · ${viewer.value?.siteName ?? 'webStation'}` })
watch(error, (failure) => {
  if (failure instanceof ApiError && failure.status === 401) void router.replace('/login')
})

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  announceSessionChange(false)
  await router.replace('/')
})
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="viewer" :signing-out="signingOut" navigation @logout="signOut" />
    <main id="main-content" class="document-page" tabindex="-1" :aria-busy="pending">
      <h1>个人后台</h1>
      <p v-if="pending" role="status">正在验证会话…</p>
      <template v-else-if="viewer">
        <p>已登录为 {{ viewer.username }}。</p>
        <p>可在数据管理维护卡片资料，在布局配置中摆放卡片并保存到个人首页。</p>
        <p v-if="signOutFailed" role="alert">暂时无法确认退出，请重试。</p>
        <RouterLink class="outline-link" to="/workspace/layout">布局配置</RouterLink>
        <RouterLink class="outline-link" to="/workspace/cards">数据管理</RouterLink>
        <RouterLink class="outline-link" to="/workspace/backup">导入与导出</RouterLink>
        <RouterLink class="outline-link" to="/workspace/appearance">站点配置</RouterLink>
        <RouterLink class="outline-link" to="/workspace/account">账号设置</RouterLink>
        <RouterLink v-if="viewer.canManageSite" class="outline-link" to="/workspace/admin">站点管理</RouterLink>
        <RouterLink class="outline-link" to="/">返回首页</RouterLink>
      </template>
      <template v-else-if="error && !(error instanceof ApiError && error.status === 401)">
        <p role="alert">暂时无法验证会话，请稍后重试。</p>
        <button class="outline-link" type="button" @click="refresh">重试</button>
      </template>
    </main>
  </div>
</template>
