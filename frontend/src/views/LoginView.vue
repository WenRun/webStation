<script setup lang="ts">
import { onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ApiError, loadPublicSite, login } from '../app/api'
import { announceSessionChange } from '../app/session'
import PublicShell from '../public/PublicShell.vue'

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
  <PublicShell :name="name" :logo-url="logo">
    <section class="panel auth-card" aria-labelledby="login-title">
      <h1 id="login-title">登录 {{ name }}</h1>
      <p>打开你的个人导航。</p>
      <p v-if="route.query.registered === '1'" class="auth-notice" role="status">注册成功，请使用新账号登录。</p>
      <form method="post" :aria-busy="pending" @submit.prevent="submit">
        <label class="field">用户名
          <input id="username" v-model="username" name="username" autocomplete="username" autocapitalize="none" required :disabled="pending" />
        </label>
        <label class="field">密码
          <input id="password" v-model="password" name="password" type="password" autocomplete="current-password"
            required :disabled="pending" />
        </label>
        <p v-if="message" class="form-error" role="alert">{{ message }}</p>
        <button class="button primary" type="submit" :disabled="pending">{{ pending ? '登录中…' : '登录' }}</button>
      </form>
      <p v-if="registrationAvailable" class="auth-bottom">还没有账号？ <RouterLink to="/register">创建账号</RouterLink></p>
      <p class="auth-notice">邮箱、手机号不能用于登录或自助找回密码。</p>
    </section>
  </PublicShell>
</template>
