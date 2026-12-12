<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch, watchEffect } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import { ApiError, loadAppearance, loadSession, saveAppearance, uploadBackgrounds, uploadLogo, type AppearanceConfig,
  type AppearanceVisibility, type Filing } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import { BACKGROUND_MAX_BYTES, encodeBackgroundBatch, GALLERY_LIMIT, imageError, inheritAppearance, LOGO_MAX_BYTES, withGallery } from '../appearance/draft'
import { safeAssetUrl } from '../station/assetUrls'
import StationHeader from '../station/StationHeader.vue'

const router = useRouter()
const draft = ref(inheritAppearance())
const staged = ref(new Set<string>())
const busy = ref(false)
const rechecking = ref(false)
const identityRetry = ref(false)
const notice = ref('')
const problem = ref('')
const conflict = ref(false)
let operation: AbortController | undefined
let probe: AbortController | undefined
const { value: state, error, pending, refresh, clear } = useSessionRead(loadAppearance, { onForeground: () => { void confirmIdentity() } })
const personal = computed(() => state.value?.scope === 'personal')
const dirty = computed(() => !!state.value && JSON.stringify(draft.value) !== JSON.stringify(state.value.config))
const busyLabel = computed(() => busy.value ? '正在处理…' : '')
const { signingOut, signOutFailed, signOut } = useSignOut(async () => {
  clear()
  announceSessionChange(false)
  await router.replace('/')
})
const locked = computed(() => busy.value || signingOut.value || rechecking.value || identityRetry.value)
const modes = { fixed: '固定', rotation: '轮播', random: '随机', builtin: '内置背景' }
const flags: { key: keyof AppearanceVisibility; label: string }[] = [
  { key: 'logo', label: '顶部 Logo' }, { key: 'name', label: '顶部名称' }, { key: 'filings', label: '底部备案' },
]
const filings: { key: 'icp' | 'police'; label: string }[] = [{ key: 'icp', label: 'ICP 备案' }, { key: 'police', label: '公安备案' }]
const previewName = computed(() => draft.value.name?.trim() || (personal.value ? state.value?.defaults.name : 'webStation'))
const previewLogo = computed(() => draft.value.logoAssetId ? mediaUrl(draft.value.logoAssetId)
  : personal.value ? state.value?.defaults.logoUrl : undefined)
const showLogo = computed(() => draft.value.visibility.logo ?? state.value?.defaults.visibility.logo ?? true)
const showName = computed(() => draft.value.visibility.name ?? state.value?.defaults.visibility.name ?? true)

watch(state, snapshot => {
  // 换号、失效或重新载入后抛弃本地草稿，不把资源 ID 或个人设置保留给下一会话。
  operation?.abort()
  probe?.abort()
  busy.value = false
  rechecking.value = false
  identityRetry.value = false
  draft.value = snapshot ? structuredClone(snapshot.config) : inheritAppearance()
  staged.value = new Set()
  problem.value = ''
  conflict.value = false
  if (!snapshot) notice.value = ''
}, { flush: 'sync' })
watch(error, failure => { if (failure instanceof ApiError && failure.status === 401) void router.replace('/login') })
watchEffect(() => { document.title = `站点配置 · ${state.value?.effective.name ?? 'webStation'}` })

async function confirmIdentity() {
  const snapshot = state.value
  if (!snapshot) { if (!pending.value) void refresh(); return }
  probe?.abort()
  const request = new AbortController()
  probe = request
  rechecking.value = true
  try {
    const viewer = await loadSession(request.signal)
    if (request.signal.aborted) return
    if (viewer.username !== snapshot.viewer.username || viewer.canManageSite !== (snapshot.scope === 'site')) void refresh()
    else identityRetry.value = false
  } catch (failure) {
    if (!request.signal.aborted) {
      if (failure instanceof ApiError && failure.status === 401) { clear(); void router.replace('/login') }
      else identityRetry.value = true
    }
  } finally {
    if (probe === request) rechecking.value = false
  }
}

function confirmLeave() { return !dirty.value || window.confirm('站点配置尚未保存，确定离开吗？') }
onBeforeRouteLeave(confirmLeave)
function preventUnload(event: BeforeUnloadEvent) { if (dirty.value) { event.preventDefault(); event.returnValue = '' } }
onMounted(() => window.addEventListener('beforeunload', preventUnload))
onUnmounted(() => { operation?.abort(); probe?.abort(); window.removeEventListener('beforeunload', preventUnload) })

function mediaUrl(id: string, mobile = false) {
  const scope = state.value?.scope === 'site' && !staged.value.has(id) ? 'public/' : ''
  return safeAssetUrl(`/api/${scope}assets/${id}${mobile ? '?variant=mobile' : ''}`)
}

function setFiling(kind: 'icp' | 'police', field: keyof Filing, event: Event) {
  const value = (event.target as HTMLInputElement).value
  const previous = draft.value[kind] ?? { label: '', url: null }
  draft.value[kind] = field === 'label' ? { ...previous, label: value } : { ...previous, url: value || null }
}

function restoreDefaults() {
  draft.value = inheritAppearance()
  notice.value = '已在草稿中恢复站点默认，保存后生效。'
  problem.value = ''
}

function move(index: number, direction: number) {
  const images = [...draft.value.imageIds]
  const next = index + direction
  if (next < 0 || next >= images.length) return
  const [image] = images.splice(index, 1)
  images.splice(next, 0, image!)
  draft.value = withGallery(draft.value, images)
}

function removeImage(id: string) { draft.value = withGallery(draft.value, draft.value.imageIds.filter(image => image !== id)) }

async function run(action: (snapshot: NonNullable<typeof state.value>, signal: AbortSignal) => Promise<void>) {
  const snapshot = state.value
  if (!snapshot || locked.value) return
  const request = new AbortController()
  operation = request
  busy.value = true
  notice.value = ''
  problem.value = ''
  try {
    await action(snapshot, request.signal)
  } catch (failure) {
    if (request.signal.aborted) return
    const code = failure instanceof ApiError ? failure.code : undefined
    if (failure instanceof ApiError && failure.status === 401) { clear(); void router.replace('/login'); return }
    conflict.value = code === 'APPEARANCE_CONFLICT' || conflict.value
    const messages: Record<string, string> = {
      MEDIA_NOT_FOUND: '预览已过期、用途不匹配或图片不可用，请重新选择。保存前不会改变已生效配置。',
      MEDIA_ACCOUNT_LIMIT: '媒体配额已满，请先保存已选图或等待未使用暂存过期。',
      MEDIA_STORAGE_LIMIT: '站点媒体配额已满。', IMAGE_TOO_LARGE: '图片体积超出上限。', IMAGE_BATCH_LIMIT: '本批背景体积或数量超限。',
      INVALID_IMAGE_FORMAT: '请选择静态 PNG、JPEG 或 WebP 图片。', INVALID_IMAGE: '有图片无法解码，未更新本批预览。',
      ANIMATED_IMAGE: '不支持动画图片，未更新本批预览。', IMAGE_DIMENSIONS_EXCEEDED: '图片像素过大，未更新本批预览。',
      APPEARANCE_CONFLICT: '外观已在别处修改。请重新载入；不会覆盖他人保存的外观。',
      INVALID_APPEARANCE: '请检查轮播时间和备案地址，链接须为无帐号凭据的 HTTP(S) 地址。',
    }
    problem.value = messages[code ?? ''] ?? '暂时无法完成操作，已保存的外观未改变。'
  } finally {
    if (operation === request) { busy.value = false; operation = undefined }
  }
}

function choose(event: Event, isLogo: boolean) {
  const input = event.currentTarget as HTMLInputElement
  const files = [...(input.files ?? [])]
  input.value = ''
  if (!files.length || locked.value) return
  problem.value = imageError(files, isLogo ? LOGO_MAX_BYTES : BACKGROUND_MAX_BYTES)
  if (!isLogo && files.length + draft.value.imageIds.length > GALLERY_LIMIT) problem.value = '每套图库最多 8 张图片。'
  if (problem.value) return
  void run(async (snapshot, signal) => {
    if (isLogo) {
      const logo = await uploadLogo(snapshot.viewer.username, files[0]!, signal)
      if (signal.aborted) return
      staged.value.add(logo.id)
      draft.value.logoAssetId = logo.id
    } else {
      const batch = await uploadBackgrounds(snapshot.viewer.username, encodeBackgroundBatch(files), signal)
      if (signal.aborted) return
      for (const image of batch) staged.value.add(image.id)
      draft.value = withGallery(draft.value, [...draft.value.imageIds, ...batch.map(image => image.id)])
    }
    notice.value = '图片已生成预览，保存后才生效。'
  })
}

function save() {
  if (!dirty.value || conflict.value) return
  void run(async (snapshot, signal) => {
    const saved = await saveAppearance(snapshot.viewer.username, snapshot.scope, snapshot.revision, draft.value, signal)
    if (signal.aborted) return
    if (saved.viewer.username !== snapshot.viewer.username) { void refresh(); return }
    state.value = saved
    notice.value = saved.scope === 'site' ? '站点默认外观已保存。' : '个人外观已保存。'
  })
}
</script>

<template>
  <div class="page-width">
    <StationHeader name="webStation" :viewer="rechecking || identityRetry ? undefined : state?.viewer" :signing-out="locked" navigation @logout="confirmLeave() && signOut()" />
    <main id="main-content" class="document-page appearance-page" tabindex="-1" :aria-busy="pending || locked">
      <h1>站点配置</h1>
      <p v-if="pending" role="status">正在读取外观…</p>
      <p v-else-if="rechecking" role="status">正在复核账号…</p>
      <template v-else-if="identityRetry">
        <p role="alert">无法复核登录状态，请确认网络后重试。当前草稿未丢弃。</p>
        <button type="button" class="outline-link" @click="confirmIdentity">重新复核账号</button>
      </template>
      <template v-else-if="state">
        <p>{{ personal ? '只改变自己的导航；留空的项目继承站点默认值。' : '这些设置用于访客、公开页面及未设置个人外观的账号。' }}</p>
        <form @submit.prevent="save">
          <div class="appearance-actions">
            <button type="submit" class="outline-link primary" :disabled="locked || !dirty || conflict">{{ personal ? '保存个人配置' : '保存站点配置' }}</button>
            <button v-if="personal" type="button" class="outline-link" :disabled="locked" @click="restoreDefaults">恢复站点默认</button>
            <RouterLink class="outline-link" :to="personal ? '/' : '/?view=public'" target="_blank" rel="noopener">{{ personal ? '查看本人导航' : '查看访客页' }}</RouterLink>
          </div>
          <p v-if="busyLabel" role="status">{{ busyLabel }}</p>
          <p v-if="notice" role="status">{{ notice }}</p>
          <p v-if="problem" class="form-error" role="alert">{{ problem }}</p>
          <p v-if="signOutFailed" role="alert">暂时无法退出，请稍后重试。</p>
          <button v-if="conflict" type="button" class="outline-link" :disabled="locked" @click="confirmLeave() && refresh()">重新载入外观</button>
          <fieldset :disabled="locked">
            <legend>站名和 Logo</legend>
            <label class="appearance-field">站点名称<input v-model="draft.name" maxlength="128" :placeholder="personal ? state.defaults.name : 'webStation'" /></label>
            <div class="brand-preview" aria-label="导航标识预览">
              <img v-if="showLogo" :src="safeAssetUrl(previewLogo) || '/favicon.svg'" alt="" />
              <strong v-if="showName">{{ previewName }}</strong>
              <small v-if="!showName && !showLogo">导航不显示名称或 Logo；登录及后台页眉仍显示标识。</small>
            </div>
            <label class="appearance-field">选择 Logo（最多 512 KiB）
              <input type="file" accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp" @change="choose($event, true)" />
            </label>
            <button type="button" v-if="draft.logoAssetId" class="outline-link" @click="draft.logoAssetId = null">{{ personal ? 'Logo 跟随默认' : '移除 Logo' }}</button>
          </fieldset>
          <fieldset :disabled="locked">
            <legend>备案信息</legend>
            <div class="appearance-fields">
              <div v-for="filing in filings" :key="filing.key" class="filing-fields">
                <label class="appearance-field">{{ filing.label }}号
                  <input :value="draft[filing.key]?.label ?? ''" maxlength="128" :placeholder="personal ? '留空继承该项默认' : '可留空'"
                    @input="setFiling(filing.key, 'label', $event)" />
                </label>
                <label class="appearance-field">{{ filing.label }}链接
                  <input :value="draft[filing.key]?.url ?? ''" maxlength="2048" inputmode="url" placeholder="可选 HTTP(S) 链接"
                    @input="setFiling(filing.key, 'url', $event)" />
                </label>
              </div>
            </div>
            <small>各自按「号码和链接」成组继承。填写个人号码后，不使用站点默认链接。</small>
          </fieldset>
          <fieldset :disabled="locked">
            <legend>导航显示</legend>
            <div class="appearance-fields">
              <div class="appearance-field" v-for="flag in flags" :key="flag.key">
                <label :for="`appearance-show-${flag.key}`">{{ flag.label }}</label>
                <select :id="`appearance-show-${flag.key}`" v-model="draft.visibility[flag.key]">
                  <option v-if="personal" :value="null">跟随默认（{{ state.defaults.visibility[flag.key] ? '显示' : '隐藏' }}）</option>
                  <option :value="true">显示</option><option :value="false">隐藏</option>
                </select>
              </div>
            </div>
          </fieldset>
          <fieldset :disabled="locked">
            <legend>背景图库</legend>
            <p v-if="!draft.imageIds.length">{{ personal ? `当前继承站点背景：${modes[state.defaults.background.mode]}。` : '未添加背景，使用内置背景。' }}</p>
            <label class="appearance-field">添加背景（最多 8 张，单张 2 MiB）
              <input type="file" multiple accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp" @change="choose($event, false)" />
            </label>
            <ol v-if="draft.imageIds.length" class="appearance-gallery">
              <li v-for="(id, i) in draft.imageIds" :key="id">
                <img :src="mediaUrl(id, true)" :alt="`背景 ${i + 1} 预览`" loading="lazy" />
                <div class="gallery-actions">
                  <button type="button" class="outline-link" :aria-label="`上移背景 ${i + 1}`" :disabled="i === 0" @click="move(i, -1)">上移</button>
                  <button type="button" class="outline-link" :aria-label="`下移背景 ${i + 1}`" :disabled="i === draft.imageIds.length - 1" @click="move(i, 1)">下移</button>
                  <button type="button" class="outline-link" :aria-label="`删除背景 ${i + 1}`" @click="removeImage(id)">删除</button>
                </div>
              </li>
            </ol>
            <div v-if="draft.imageIds.length" class="appearance-fields">
              <div class="appearance-field">
                <label for="appearance-mode">背景模式</label>
                <select id="appearance-mode" v-model="draft.mode"><option value="random">随机</option><option value="rotation">轮播</option><option value="fixed">固定</option></select>
              </div>
              <label v-if="draft.mode === 'rotation'" class="appearance-field">轮播间隔（秒）
                <input type="number" v-model.number="draft.intervalSeconds" min="5" max="120" step="1" required />
              </label>
              <div v-if="draft.mode === 'fixed'" class="appearance-field">
                <label for="appearance-fixed">固定背景</label>
                <select id="appearance-fixed" v-model="draft.fixedAssetId"><option v-for="(id, i) in draft.imageIds" :key="id" :value="id">背景 {{ i + 1 }}</option></select>
              </div>
            </div>
          </fieldset>
        </form>
        <p><RouterLink to="/workspace">返回个人后台</RouterLink></p>
      </template>
      <template v-else-if="error">
        <p role="alert">暂时无法读取配置，请重试。</p>
        <button type="button" class="outline-link" @click="refresh">重试</button>
      </template>
    </main>
  </div>
</template>

<style scoped>
.appearance-page { max-width: 1030px; }
.appearance-page fieldset { min-width: 0; border: 1px solid var(--border); border-radius: 12px; margin: 18px 0; padding: 13px; }
.appearance-page legend { font-weight: 700; }
.appearance-actions, .gallery-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.primary:not(:disabled) { background: var(--accent); color: #fff; }
.appearance-field { display: grid; gap: 5px; margin: 8px 0; }
.appearance-field :is(input, select) { width: 100%; min-width: 0; min-height: 38px; border: 1px solid var(--border);
  border-radius: 7px; padding: 5px 8px; background: #fff; font: inherit; }
.appearance-fields, .appearance-gallery { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 210px), 1fr)); gap: 12px; }
.appearance-gallery { padding-left: 24px; }
.appearance-gallery img { width: 100%; aspect-ratio: 16 / 10; object-fit: cover; border-radius: 8px; background: #f2f6fc; }
.brand-preview { display: flex; align-items: center; gap: 8px; min-height: 44px; overflow-wrap: anywhere; }
.brand-preview img { width: 36px; height: 36px; object-fit: contain; }
</style>
