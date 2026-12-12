<script setup lang="ts">
import { onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, loadPublicSite, login } from '../app/api'
import { announceSessionChange } from '../app/session'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const route = useRoute()
const name = ref('webStation')
const logo = ref<string | null>()
const registrationAvailable = ref(false)
const username = ref('')
const password = ref('')
const pending = ref(false)
const message = ref('')
const page = new AbortController()

watchEffect(() => { document.title = `登录 · ${name.value}` })
onMounted(async () => {
  try {
    const site = await loadPublicSite(page.signal)
    if (!page.signal.aborted) {
      name.value = site.name
      logo.value = site.logoUrl
      registrationAvailable.value = site.registrationAvailable
    }
  } catch {
    // 登录表单不等待站点名称等非必要信息。
  }
})
onUnmounted(() => {
  page.abort()
  password.value = ''
})

async function submit() {
  if (pending.value) return
  pending.value = true
  message.value = ''
  try {
    await login(username.value, password.value, page.signal)
    announceSessionChange(page.signal.aborted)
    if (!page.signal.aborted) await router.replace('/')
  } catch (failure) {
    if (page.signal.aborted) return
    const status = failure instanceof ApiError ? failure.status : undefined
    message.value = status === 401 ? '用户名或密码错误。'
      : status === 429 ? '尝试次数过多，请稍后再试。'
      : status === 403 ? '会话校验失败，请重试。'
      : '暂时无法登录，请稍后再试。'
  } finally {
    password.value = ''
    pending.value = false
  }
}
</script>

<template>
  <div class="page-width">
    <StationHeader :name="name" :logo-url="logo" />
    <main id="main-content" class="document-page login-page" tabindex="-1">
      <h1>登录</h1>
      <p v-if="route.query.registered === '1'" role="status">注册成功，请使用新账号登录。</p>
      <form class="login-form" method="post" :aria-busy="pending" @submit.prevent="submit">
        <label for="username">用户名</label>
        <input id="username" v-model="username" name="username" autocomplete="username" required :disabled="pending" />
        <label for="password">密码</label>
        <input id="password" v-model="password" name="password" type="password" autocomplete="current-password"
          required :disabled="pending" />
        <p v-if="message" class="form-error" role="alert">{{ message }}</p>
        <button class="outline-link" type="submit" :disabled="pending">{{ pending ? '登录中…' : '登录' }}</button>
      </form>
      <p v-if="registrationAvailable">还没有账号？<RouterLink to="/register">自助注册</RouterLink></p>
      <p>邮箱、手机号不能用于登录或自助找回密码。</p>
    </main>
  </div>
</template>
