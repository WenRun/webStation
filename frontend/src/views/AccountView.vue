<script setup lang="ts">
import { onUnmounted, ref, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, changePassword, loadProfile, saveProfile } from '../app/api'
import { passwordHint, validPassword } from '../app/accountForms'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const { value: profile, error, pending, refresh, clear } = useSessionRead(loadProfile)
const email = ref('')
const phone = ref('')
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const busy = ref<'profile' | 'password'>()
const profileError = ref('')
const passwordError = ref('')
const notice = ref<{ username: string; text: string }>()
let activeOperation: AbortController | undefined

function clearPasswords() {
  currentPassword.value = ''
  newPassword.value = ''
  confirmPassword.value = ''
}

function cancelOperation() {
  activeOperation?.abort()
  activeOperation = undefined
  busy.value = undefined
}

watchEffect(() => { document.title = '账号设置 · webStation' })
watch(profile, (loaded) => {
  // 会话重查或换号时清空旧表单，并让未完成的请求不再更新页面。
  cancelOperation()
  email.value = loaded?.email ?? ''
  phone.value = loaded?.phone ?? ''
  clearPasswords()
  profileError.value = ''
  passwordError.value = ''
  if (loaded && notice.value?.username !== loaded.username) notice.value = undefined
}, { flush: 'sync' })
watch(error, (failure) => {
  if (failure instanceof ApiError && failure.status === 401) void router.replace('/login')
})
onUnmounted(() => {
  cancelOperation()
  email.value = ''
  phone.value = ''
  clearPasswords()
})

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  notice.value = undefined
  announceSessionChange(false)
  await router.replace('/')
})

function startOperation(kind: 'profile' | 'password') {
  const request = new AbortController()
  activeOperation = request
  busy.value = kind
  notice.value = undefined
  profileError.value = ''
  passwordError.value = ''
  return request
}

function finishOperation(request: AbortController) {
  if (activeOperation === request) {
    activeOperation = undefined
    busy.value = undefined
  }
}

function recoverSession(failure: unknown) {
  if (!(failure instanceof ApiError) || failure.status !== 401) return false
  notice.value = undefined
  announceSessionChange()
  return true
}

async function submitProfile() {
  const username = profile.value?.username
  if (!username || busy.value || signingOut.value) return
  const request = startOperation('profile')
  try {
    const saved = await saveProfile(username, email.value, phone.value, request.signal)
    if (request.signal.aborted) return
    if (saved.username !== username) { announceSessionChange(); return }
    profile.value = saved
    notice.value = { username, text: '资料已保存。' }
  } catch (failure) {
    if (request.signal.aborted || recoverSession(failure)) return
    const error = failure instanceof ApiError ? failure : undefined
    profileError.value = error?.code === 'INVALID_EMAIL' ? '邮箱格式不正确。'
      : error?.code === 'INVALID_PHONE' ? '手机号格式不正确，可包含国家或地区代码。'
      : '暂时无法保存资料，请重试。'
  } finally {
    finishOperation(request)
  }
}

async function submitPassword() {
  const username = profile.value?.username
  if (!username || busy.value || signingOut.value) return
  notice.value = undefined
  if (!validPassword(newPassword.value)) { passwordError.value = passwordHint; return }
  if (newPassword.value !== confirmPassword.value) { passwordError.value = '两次输入的密码不一致。'; return }
  const request = startOperation('password')
  try {
    await changePassword(username, currentPassword.value, newPassword.value, confirmPassword.value, request.signal)
    if (request.signal.aborted) return
    notice.value = { username, text: '密码已修改，其他设备需要重新登录。' }
    announceSessionChange()
  } catch (failure) {
    if (request.signal.aborted || recoverSession(failure)) return
    const error = failure instanceof ApiError ? failure : undefined
    passwordError.value = error?.code === 'INVALID_CURRENT_PASSWORD' ? '当前密码不正确。'
      : error?.status === 429 ? '尝试次数过多，请稍后再试。'
      : '暂时无法修改密码，请重试。'
  } finally {
    if (activeOperation === request) clearPasswords()
    finishOperation(request)
  }
}
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="profile" :signing-out="signingOut || !!busy" navigation @logout="signOut" />
    <main id="main-content" class="document-page account-page" tabindex="-1" :aria-busy="pending">
      <h1>账号设置</h1>
      <p v-if="pending" role="status">正在验证会话…</p>
      <template v-else-if="profile">
        <p>用户名：{{ profile.username }}</p>
        <p v-if="notice?.username === profile.username" role="status">{{ notice.text }}</p>
        <p v-if="signOutFailed" role="alert">暂时无法确认退出，请重试。</p>
        <section aria-labelledby="contact-section">
          <h2 id="contact-section">联系方式</h2>
          <p>邮箱和手机号仅本人可见，均可留空。清空后点击保存，不用于登录或找回密码。</p>
          <form class="login-form" method="post" :aria-busy="busy === 'profile'" @submit.prevent="submitProfile">
            <label for="profile-email">邮箱</label>
            <input id="profile-email" v-model="email" type="email" maxlength="254" autocomplete="email" :disabled="!!busy || signingOut" />
            <label for="profile-phone">手机号</label>
            <input id="profile-phone" v-model="phone" type="tel" maxlength="32" autocomplete="tel" :disabled="!!busy || signingOut" />
            <p v-if="profileError" class="form-error" role="alert">{{ profileError }}</p>
            <button class="outline-link" type="submit" :disabled="!!busy || signingOut">保存资料</button>
          </form>
        </section>
        <section aria-labelledby="password-section">
          <h2 id="password-section">修改密码</h2>
          <form class="login-form" method="post" :aria-busy="busy === 'password'" @submit.prevent="submitPassword">
            <label for="current-password">当前密码</label>
            <input id="current-password" v-model="currentPassword" type="password" autocomplete="current-password" required
              :disabled="!!busy || signingOut" />
            <label for="new-password">新密码</label>
            <input id="new-password" v-model="newPassword" type="password" autocomplete="new-password" aria-describedby="new-password-hint"
              required :disabled="!!busy || signingOut" />
            <small id="new-password-hint">{{ passwordHint }}</small>
            <label for="confirm-new-password">确认新密码</label>
            <input id="confirm-new-password" v-model="confirmPassword" type="password" autocomplete="new-password"
              required :disabled="!!busy || signingOut" />
            <p v-if="passwordError" class="form-error" role="alert">{{ passwordError }}</p>
            <button class="outline-link" type="submit" :disabled="!!busy || signingOut">修改密码</button>
          </form>
        </section>
        <p><RouterLink to="/workspace">返回个人后台</RouterLink></p>
      </template>
      <template v-else-if="error && !(error instanceof ApiError && error.status === 401)">
        <p role="alert">暂时无法读取账号资料，请稍后重试。</p>
        <button class="outline-link" type="button" @click="refresh">重试</button>
      </template>
    </main>
  </div>
</template>
