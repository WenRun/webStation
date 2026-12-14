<script setup lang="ts">
import { computed, onUnmounted, ref, shallowRef, watch, watchEffect } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError, changePassword, loadProfile, saveProfile, uploadAvatar } from '../app/api'
import { avatarFileError } from '../app/avatar'
import { passwordHint, validPassword } from '../app/accountForms'
import { notify } from '../app/toast'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationAvatar from '../station/StationAvatar.vue'
import PageHeading from '../workspace/PageHeading.vue'

const router = useRouter()
const { value: profile, error, pending, refresh, clear } = useSessionRead(loadProfile)
const email = ref('')
const phone = ref('')
const currentPassword = ref('')
const newPassword = ref('')
const confirmPassword = ref('')
const busy = ref<'profile' | 'password' | 'avatar'>()
const avatarDraft = shallowRef<{ id: string | null; url: string | null }>()
const avatarPreview = computed(() => avatarDraft.value ? avatarDraft.value.url : profile.value?.avatarUrl)
const avatarError = ref('')
const profileError = ref('')
const passwordError = ref('')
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

watchEffect(() => { document.title = `账号设置 · ${profile.value?.siteName ?? 'webStation'}` })
watch(profile, (loaded) => {
  // 会话重查或换号时清空旧表单，并让未完成的请求不再更新页面。
  cancelOperation()
  email.value = loaded?.email ?? ''
  phone.value = loaded?.phone ?? ''
  resetAvatar()
  clearPasswords()
  profileError.value = ''
  passwordError.value = ''
}, { flush: 'sync' })
watch(error, (failure) => {
  if (failure instanceof ApiError && failure.status === 401) void router.replace('/login')
})
onUnmounted(() => {
  cancelOperation()
  email.value = ''
  phone.value = ''
  resetAvatar()
  clearPasswords()
})

const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  announceSessionChange(false)
  await router.replace('/')
})

function startOperation(kind: 'profile' | 'password' | 'avatar') {
  const request = new AbortController()
  activeOperation = request
  busy.value = kind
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
  announceSessionChange()
  return true
}

function resetAvatar() {
  avatarDraft.value = undefined
  avatarError.value = ''
}

function removeAvatar() {
  avatarDraft.value = { id: null, url: null }
  avatarError.value = ''
}

const locked = computed(() => !!busy.value || signingOut.value)

async function pickAvatar(event: Event) {
  const picker = event.currentTarget as HTMLInputElement
  const file = picker.files?.[0]
  picker.value = ''
  const username = profile.value?.username
  if (!file || !username || busy.value || signingOut.value) return
  avatarError.value = avatarFileError(file)
  if (avatarError.value) return
  const request = startOperation('avatar')
  try {
    // 只预览服务端重新编码的暂存 PNG；不把原件写进 DOM 或浏览器存储。
    const staged = await uploadAvatar(username, file, request.signal)
    if (!request.signal.aborted) avatarDraft.value = { id: staged.id, url: staged.url }
  } catch (failure) {
    if (request.signal.aborted || recoverSession(failure)) return
    const code = failure instanceof ApiError ? failure.code : undefined
    const messages: Record<string, string> = {
      IMAGE_TOO_LARGE: '头像文件不能超过 512 KiB。', INVALID_IMAGE_FORMAT: '请选择 PNG、JPEG 或 WebP 图片。',
      INVALID_IMAGE: '图片损坏或无法读取，请选择另一张。', ANIMATED_IMAGE: '不支持动画头像。',
      IMAGE_DIMENSIONS_EXCEEDED: '图片像素过大，请缩小后再上传。',
      MEDIA_ACCOUNT_LIMIT: '此账号的暂存图片已达上限，请保存已选图片或等待过期清理。',
      MEDIA_BUSY: '图片处理暂忙，请稍后重试。',
    }
    avatarError.value = messages[code ?? ''] ?? '暂时无法上传头像，已保存的头像不会改变。'
  } finally {
    finishOperation(request)
  }
}

async function submitProfile() {
  const username = profile.value?.username
  if (!username || busy.value || signingOut.value) return
  const request = startOperation('profile')
  avatarError.value = ''
  try {
    const saved = await saveProfile(username, {
      email: email.value, phone: phone.value, ...(avatarDraft.value ? { avatarAssetId: avatarDraft.value.id } : {}),
    }, request.signal)
    if (request.signal.aborted) return
    if (saved.username !== username) { announceSessionChange(); return }
    profile.value = saved
    notify('资料已保存。')
  } catch (failure) {
    if (request.signal.aborted || recoverSession(failure)) return
    const error = failure instanceof ApiError ? failure : undefined
    profileError.value = error?.code === 'INVALID_EMAIL' ? '邮箱格式不正确。'
      : error?.code === 'INVALID_PHONE' ? '手机号格式不正确，可包含国家或地区代码。'
      : error?.code === 'MEDIA_NOT_FOUND' ? '头像预览已过期或文件不可用，请重新选择。旧头像未改变。'
      : '暂时无法保存资料，请重试。'
  } finally {
    finishOperation(request)
  }
}

async function submitPassword() {
  const username = profile.value?.username
  if (!username || busy.value || signingOut.value) return
  if (!validPassword(newPassword.value)) { passwordError.value = passwordHint; return }
  if (newPassword.value !== confirmPassword.value) { passwordError.value = '两次输入的密码不一致。'; return }
  const request = startOperation('password')
  try {
    await changePassword(username, currentPassword.value, newPassword.value, confirmPassword.value, request.signal)
    if (request.signal.aborted) return
    notify('密码已修改，其他设备需要重新登录。')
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
  <PageHeading title="账号设置" lead="管理个人资料与登录凭据。">
    <template #actions>
      <button class="button subtle" type="button" :disabled="locked" @click="signOut">退出登录</button>
    </template>
  </PageHeading>
  <p v-if="signOutFailed" class="form-error page-error" role="alert">暂时无法确认退出，请重试。</p>
  <p v-if="pending" class="page-state" role="status">正在验证会话…</p>
  <div v-else-if="profile" class="settings-grid">
    <form class="panel setting-card" method="post" :aria-busy="busy === 'profile' || busy === 'avatar'" @submit.prevent="submitProfile">
      <h2>个人资料</h2>
      <p>头像和联系方式仅自己可见，联系方式不用于登录或找回密码。</p>
      <div class="profile-avatar">
        <span class="profile-avatar-preview" role="img" aria-label="头像预览">
          <StationAvatar :username="profile.username" :src="avatarPreview" />
        </span>
        <div class="profile-avatar-controls">
          <label class="field">头像（可选）
            <input id="profile-avatar" type="file" accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp"
              aria-describedby="avatar-help" :disabled="locked" @change="pickAvatar" />
          </label>
          <small id="avatar-help">PNG、JPEG 或 WebP，不超过 512 KiB。选图后只生成本人可读的暂存预览，点击「保存资料」才会更换头像。</small>
          <p v-if="busy === 'avatar'" role="status">正在校验并生成预览…</p>
          <p v-if="avatarDraft" role="status">{{ avatarDraft.id ? '预览尚未保存。' : '将在保存资料后移除头像。' }}</p>
          <p v-if="avatarError" class="form-error" role="alert">{{ avatarError }}</p>
          <div class="avatar-actions">
            <button v-if="avatarPreview" class="button compact" type="button" :disabled="locked" @click="removeAvatar">移除头像</button>
            <button v-if="avatarDraft" class="button compact" type="button" :disabled="locked" @click="resetAvatar">取消头像更改</button>
          </div>
        </div>
      </div>
      <label class="field">用户名<input :value="profile.username" readonly /></label>
      <label class="field">邮箱（可选）
        <input id="profile-email" v-model="email" type="email" maxlength="254" autocomplete="email" :disabled="locked" />
      </label>
      <label class="field">手机号码（可选）
        <input id="profile-phone" v-model="phone" type="tel" maxlength="32" autocomplete="tel" :disabled="locked" />
      </label>
      <small>邮箱和手机号仅本人可见，均可留空，不用于登录或找回密码。</small>
      <p v-if="profileError" class="form-error" role="alert">{{ profileError }}</p>
      <button class="button primary" type="submit" :disabled="locked">保存资料</button>
    </form>
    <form class="panel setting-card" method="post" :aria-busy="busy === 'password'" @submit.prevent="submitPassword">
      <h2>密码</h2>
      <p>修改后其他设备需要重新登录。</p>
      <label class="field">当前密码
        <input id="current-password" v-model="currentPassword" type="password" autocomplete="current-password" required :disabled="locked" />
      </label>
      <label class="field">新密码
        <input id="new-password" v-model="newPassword" type="password" autocomplete="new-password" aria-describedby="new-password-hint"
          required :disabled="locked" />
        <small id="new-password-hint">{{ passwordHint }}</small>
      </label>
      <label class="field">确认新密码
        <input id="confirm-new-password" v-model="confirmPassword" type="password" autocomplete="new-password" required :disabled="locked" />
      </label>
      <p v-if="passwordError" class="form-error" role="alert">{{ passwordError }}</p>
      <button class="button primary" type="submit" :disabled="locked">修改密码</button>
    </form>
  </div>
  <div v-else-if="error && !(error instanceof ApiError && error.status === 401)" class="page-state">
    <p role="alert">暂时无法读取账号资料，请稍后重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
</template>
