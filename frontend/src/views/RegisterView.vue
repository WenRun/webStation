<script setup lang="ts">
import { onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, loadPublicSite, register } from '../app/api'
import { passwordHint, usernameHint, validPassword, validUsername } from '../app/accountForms'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const page = new AbortController()
const name = ref('webStation')
const logo = ref<string | null>()
const availability = ref<'loading' | 'open' | 'closed' | 'failed'>('loading')
const username = ref('')
const password = ref('')
const confirmPassword = ref('')
const pending = ref(false)
const message = ref('')

watchEffect(() => { document.title = `注册 · ${name.value}` })
async function loadAvailability() {
  availability.value = 'loading'
  try {
    const site = await loadPublicSite(page.signal)
    if (!page.signal.aborted) {
      name.value = site.name
      logo.value = site.logoUrl
      availability.value = site.registrationAvailable ? 'open' : 'closed'
    }
  } catch {
    if (!page.signal.aborted) availability.value = 'failed'
  }
}
onMounted(loadAvailability)
onUnmounted(() => {
  page.abort()
  password.value = ''
  confirmPassword.value = ''
})

async function submit() {
  if (pending.value || availability.value !== 'open') return
  if (!validUsername(username.value)) { message.value = usernameHint; return }
  if (!validPassword(password.value)) { message.value = passwordHint; return }
  if (password.value !== confirmPassword.value) { message.value = '两次输入的密码不一致。'; return }
  pending.value = true
  message.value = ''
  try {
    await register(username.value.trim(), password.value, confirmPassword.value, page.signal)
    if (!page.signal.aborted) await router.replace({ path: '/login', query: { registered: '1' } })
  } catch (failure) {
    if (page.signal.aborted) return
    const error = failure instanceof ApiError ? failure : undefined
    if (error?.code === 'REGISTRATION_CLOSED') availability.value = 'closed'
    else message.value = error?.status === 409 ? '该用户名已被使用。'
      : error?.status === 429 ? '注册尝试过多，请稍后再试。'
      : error?.status === 403 ? '会话校验失败，请重试。'
      : error?.status === 400 ? '请检查用户名和密码要求。'
      : '暂时无法注册，请稍后再试。'
  } finally {
    password.value = ''
    confirmPassword.value = ''
    pending.value = false
  }
}
</script>

<template>
  <div class="page-width">
    <StationHeader :name="name" :logo-url="logo" />
    <main id="main-content" class="document-page login-page" tabindex="-1">
      <h1>自助注册</h1>
      <p v-if="availability === 'loading'" role="status">正在检查注册状态…</p>
      <p v-else-if="availability === 'closed'" role="status">站点暂未开放注册。</p>
      <template v-else-if="availability === 'failed'">
        <p role="alert">暂时无法加载注册状态。</p>
        <button class="outline-link" type="button" @click="loadAvailability">重试</button>
      </template>
      <template v-else>
        <p>无需填写邮箱或手机号。提交前可查看<RouterLink to="/help">使用帮助</RouterLink>和<RouterLink to="/privacy">隐私说明</RouterLink>。</p>
        <form class="login-form" method="post" :aria-busy="pending" @submit.prevent="submit">
          <label for="register-username">用户名</label>
          <input id="register-username" v-model="username" name="username" autocomplete="username" required
            aria-describedby="username-hint" :disabled="pending" />
          <small id="username-hint">{{ usernameHint }}</small>
          <label for="register-password">密码</label>
          <input id="register-password" v-model="password" name="password" type="password" autocomplete="new-password" required
            aria-describedby="password-hint" :disabled="pending" />
          <small id="password-hint">{{ passwordHint }}</small>
          <label for="register-confirm">确认密码</label>
          <input id="register-confirm" v-model="confirmPassword" name="confirmPassword" type="password" autocomplete="new-password"
            required :disabled="pending" />
          <p v-if="message" class="form-error" role="alert">{{ message }}</p>
          <button class="outline-link" type="submit" :disabled="pending">{{ pending ? '注册中…' : '注册' }}</button>
        </form>
      </template>
      <p><RouterLink to="/login">返回登录</RouterLink></p>
    </main>
  </div>
</template>
