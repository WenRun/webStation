<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch, watchEffect } from 'vue'
import { onBeforeRouteLeave, useRouter } from 'vue-router'
import { ApiError, loadAppearance, loadSession, saveAppearance, uploadBackgrounds, uploadLogo,
  type AppearanceVisibility, type Filing } from '../app/api'
import { announceSessionChange, useSessionRead } from '../app/session'
import { BACKGROUND_MAX_BYTES, encodeBackgroundBatch, GALLERY_LIMIT, imageError, inheritAppearance, LOGO_MAX_BYTES, withGallery } from '../appearance/draft'
import { notify } from '../app/toast'
import StationIcon from '../app/StationIcon.vue'
import { safeAssetUrl } from '../station/assetUrls'
import PageHeading from '../workspace/PageHeading.vue'

const router = useRouter()
const draft = ref(inheritAppearance())
const staged = ref(new Set<string>())
const busy = ref(false)
const rechecking = ref(false)
const identityRetry = ref(false)
const problem = ref('')
const conflict = ref(false)
let operation: AbortController | undefined
let probe: AbortController | undefined
const { value: state, error, pending, refresh, clear } = useSessionRead(loadAppearance, { onForeground: () => { void confirmIdentity() } })
const personal = computed(() => state.value?.scope === 'personal')
const dirty = computed(() => !!state.value && JSON.stringify(draft.value) !== JSON.stringify(state.value.config))
const locked = computed(() => busy.value || rechecking.value || identityRetry.value)
const flags: { key: keyof AppearanceVisibility; label: string }[] = [
  { key: 'logo', label: '顶部 Logo' }, { key: 'name', label: '顶部站点名称' }, { key: 'filings', label: '底部备案信息' },
]
const filings: { key: 'icp' | 'police'; label: string }[] = [{ key: 'icp', label: 'ICP 备案' }, { key: 'police', label: '公安备案' }]
const previewName = computed(() => draft.value.name?.trim() || (personal.value ? state.value?.defaults.name : 'webStation'))
const previewLogo = computed(() => draft.value.logoAssetId ? mediaUrl(draft.value.logoAssetId)
  : personal.value ? state.value?.defaults.logoUrl : undefined)
const previewLogoUrl = computed(() => safeAssetUrl(previewLogo.value))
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

// 有未保存修改时，路由跳转和关闭页面都要先确认；浏览器的离开提示只能用原生对话框。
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
  notify('已在草稿中恢复站点默认，保存后生效。')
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
    notify('图片已生成预览，保存后才生效。')
  })
}

function save() {
  if (!dirty.value || conflict.value) return
  void run(async (snapshot, signal) => {
    const saved = await saveAppearance(snapshot.viewer.username, snapshot.scope, snapshot.revision, draft.value, signal)
    if (signal.aborted) return
    if (saved.viewer.username !== snapshot.viewer.username) { void refresh(); return }
    state.value = saved
    notify(saved.scope === 'site' ? '站点默认外观已保存。' : '个人外观已保存。')
  })
}
</script>

<template>
  <PageHeading title="站点配置"
    :lead="personal ? '只改变自己的导航；留空的项目继承站点默认值。' : '这些设置用于访客、公开页面及未设置个人外观的账号。'">
    <template #actions>
      <button v-if="personal" class="button subtle" type="button" :disabled="locked" @click="restoreDefaults">恢复站点默认</button>
      <RouterLink v-else class="button subtle" to="/?view=public" target="_blank" rel="noopener">查看访客页</RouterLink>
      <button class="button primary" type="submit" form="site-config-form" :disabled="locked || !dirty || conflict">
        {{ personal ? '保存个人配置' : '保存站点配置' }}
      </button>
    </template>
  </PageHeading>
  <p v-if="pending" class="page-state" role="status">正在读取外观…</p>
  <p v-else-if="rechecking" class="page-state" role="status">正在复核账号…</p>
  <div v-else-if="identityRetry" class="page-state">
    <p role="alert">无法复核登录状态，请确认网络后重试。当前草稿未丢弃。</p>
    <button class="button" type="button" @click="confirmIdentity">重新复核账号</button>
  </div>
  <template v-else-if="state">
    <p v-if="problem" class="form-error page-error" role="alert">{{ problem }}</p>
    <p v-if="conflict" class="page-state" role="alert">
      外观已在别处修改，不会覆盖他人保存的内容。
      <button class="button" type="button" :disabled="locked" @click="confirmLeave() && refresh()">重新载入外观</button>
    </p>
    <p v-if="busy" class="page-state" role="status">正在处理图片，请稍候…</p>
    <form id="site-config-form" :aria-busy="busy" @submit.prevent="save">
      <!-- 用一个不显示边框的 fieldset 包住全部设置：处理图片或复核账号期间一次禁用所有输入。 -->
      <fieldset class="site-settings" :disabled="locked">
        <div class="settings-grid site-settings-top">
          <section class="panel setting-card site-identity" aria-labelledby="site-brand-title">
            <h2 id="site-brand-title">站点标识</h2>
            <p>{{ personal ? '名称和 Logo 留空时沿用站点默认。' : '名称和 Logo 用于公开页面及沿用默认标识的个人页面。' }}</p>
            <div class="brand site-brand-preview" role="img" aria-label="导航页顶部预览">
              <span v-if="showLogo" class="brand-mark" :class="{ uploaded: !!previewLogoUrl }">
                <img v-if="previewLogoUrl" :src="previewLogoUrl" alt="" />
                <StationIcon v-else name="grid" />
              </span>
              <span v-if="showName" class="brand-name">{{ previewName }}</span>
              <small v-if="!showName && !showLogo" class="site-brand-hidden">导航不显示名称或 Logo；登录及后台页眉仍显示标识。</small>
            </div>
            <label class="field">站点名称
              <input v-model="draft.name" maxlength="128" :placeholder="personal ? state.defaults.name : 'webStation'" autocomplete="off" />
            </label>
            <div class="site-file-row">
              <label class="field">站点 Logo
                <input type="file" accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp" aria-describedby="logo-hint" @change="choose($event, true)" />
              </label>
              <button v-if="draft.logoAssetId" class="button compact" type="button" @click="draft.logoAssetId = null">
                {{ personal ? 'Logo 跟随默认' : '恢复默认 Logo' }}
              </button>
            </div>
            <p id="logo-hint" class="small-note">PNG、JPEG 或 WebP，单张最多 512 KiB。</p>
          </section>
          <section class="panel setting-card site-filing-settings" aria-labelledby="site-filing-title">
            <h2 id="site-filing-title">备案信息</h2>
            <p>{{ personal ? '号码和链接成组继承：整组留空时使用站点默认，填写个人号码后不使用站点默认链接。' : '仅显示已填写的备案号。配置链接后可点击。' }}</p>
            <template v-for="filing in filings" :key="filing.key">
              <label class="field">{{ filing.label }}号
                <input :value="draft[filing.key]?.label ?? ''" maxlength="128" :placeholder="personal ? '留空继承该项默认' : '可留空'"
                  autocomplete="off" @input="setFiling(filing.key, 'label', $event)" />
              </label>
              <label class="field filing-field">{{ filing.label }}链接 <span class="optional-text">选填</span>
                <input :value="draft[filing.key]?.url ?? ''" maxlength="2048" inputmode="url" placeholder="https://…" autocomplete="off"
                  spellcheck="false" @input="setFiling(filing.key, 'url', $event)" />
              </label>
            </template>
          </section>
        </div>

        <section class="panel setting-card site-visibility" aria-labelledby="site-visibility-title">
          <h2 id="site-visibility-title">显示设置</h2>
          <p>Logo 和站点名称的开关只影响导航页顶部。隐藏不会删除已填写的内容。</p>
          <div class="site-visibility-fields">
            <label v-for="flag in flags" :key="flag.key" class="field">{{ flag.label }}
              <select v-model="draft.visibility[flag.key]">
                <option v-if="personal" :value="null">跟随默认（{{ state.defaults.visibility[flag.key] ? '显示' : '隐藏' }}）</option>
                <option :value="true">显示</option>
                <option :value="false">隐藏</option>
              </select>
            </label>
          </div>
        </section>

        <section class="panel setting-card site-backgrounds" aria-labelledby="site-background-title">
          <div class="site-background-head">
            <div>
              <h2 id="site-background-title">导航页背景</h2>
              <p>{{ personal ? '不添加图片时沿用站点默认背景。' : '这组图片用于访客和未上传个人背景的用户，可调整轮播顺序。' }}</p>
            </div>
            <label class="field site-background-add">添加背景图片
              <input type="file" multiple accept="image/png,image/jpeg,image/webp,.png,.jpg,.jpeg,.webp" @change="choose($event, false)" />
            </label>
          </div>
          <!-- 展示模式始终可见：没有图片时保存的模式留待添加图片后生效，首页在这之前使用默认背景。 -->
          <fieldset class="background-mode-options">
            <legend>展示模式</legend>
            <div class="background-mode-grid">
              <label><input v-model="draft.mode" type="radio" value="random" /><span><strong>随机</strong><small>每次进入首页随机选一张</small></span></label>
              <label><input v-model="draft.mode" type="radio" value="rotation" /><span><strong>轮播</strong><small>按下方图片顺序依次切换</small></span></label>
              <label><input v-model="draft.mode" type="radio" value="fixed" /><span><strong>固定</strong><small>始终使用指定的一张图片</small></span></label>
            </div>
          </fieldset>
          <label v-if="draft.mode === 'rotation'" class="field mode-field">轮播间隔（秒）
            <input v-model.number="draft.intervalSeconds" type="number" min="5" max="120" step="1" required />
          </label>
          <label v-if="draft.mode === 'fixed' && draft.imageIds.length" class="field mode-field">固定图片
            <select v-model="draft.fixedAssetId">
              <option v-for="(id, i) in draft.imageIds" :key="id" :value="id">背景 {{ i + 1 }}</option>
            </select>
          </label>
          <div v-if="draft.imageIds.length" class="site-background-list" aria-label="背景图片库">
              <figure v-for="(id, i) in draft.imageIds" :key="id" class="site-background-item">
                <img :src="mediaUrl(id, true)" :alt="`背景 ${i + 1} 预览`" loading="lazy" />
                <figcaption>
                  <span class="background-image-name">{{ i + 1 }}. 背景 {{ i + 1 }}</span>
                  <span v-if="draft.mode === 'fixed' && draft.fixedAssetId === id" class="pill">固定</span>
                  <div class="inline image-actions">
                    <button class="button compact" type="button" :aria-label="`上移背景 ${i + 1}`" :disabled="i === 0" @click="move(i, -1)">上移</button>
                    <button class="button compact" type="button" :aria-label="`下移背景 ${i + 1}`" :disabled="i === draft.imageIds.length - 1"
                      @click="move(i, 1)">下移</button>
                    <button class="button compact danger" type="button" :aria-label="`删除背景 ${i + 1}`" @click="removeImage(id)">删除</button>
                  </div>
                </figcaption>
              </figure>
            </div>
          <p v-else class="site-empty-background">{{ personal ? '未添加个人图片，当前使用站点默认背景和展示模式。' : '未设置图片，导航页将使用默认背景。' }}</p>
          <p class="small-note">已添加 {{ draft.imageIds.length }} / {{ GALLERY_LIMIT }} 张，单张最大 2 MiB。</p>
        </section>
      </fieldset>
    </form>
  </template>
  <div v-else-if="error" class="page-state">
    <p role="alert">暂时无法读取配置，请重试。</p>
    <button class="button" type="button" @click="refresh">重试</button>
  </div>
</template>
