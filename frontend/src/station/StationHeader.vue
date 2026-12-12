<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, useId, watch } from 'vue'
import type { AppearanceVisibility, SessionViewer } from '../app/api'
import StationAvatar from './StationAvatar.vue'
import { safeAssetUrl } from './assetUrls'
import { networkLabels, type NetworkPreference, type NetworkStatus } from './network'

const props = defineProps<{ name: string; logoUrl?: string | null; visibility?: AppearanceVisibility; navigation?: boolean; viewer?: SessionViewer; signingOut?: boolean; network?: NetworkStatus; canPublish?: boolean }>()
const emit = defineEmits<{ logout: []; 'select-network': [mode: NetworkPreference] }>()
type Disclosure = 'network' | 'account'
const open = ref<Disclosure>()
// 导航显隐只在传入显式开关时生效；登录、后台和帮助仍显示自己的完整品牌。
const brandName = computed(() => props.visibility ? props.name : props.viewer?.siteName ?? props.name)
const currentLogo = computed(() => safeAssetUrl(props.visibility ? props.logoUrl : props.viewer?.siteLogoUrl ?? props.logoUrl))
const failedLogo = ref('')
watch(currentLogo, () => { failedLogo.value = '' })
const networkArea = ref<HTMLElement>()
const accountArea = ref<HTMLElement>()
const networkTrigger = ref<HTMLButtonElement>()
const accountTrigger = ref<HTMLButtonElement>()
const networkId = useId()
const accountId = useId()
const modes = ['auto', 'lan', 'wan'] as const
const area = (which: Disclosure) => which === 'network' ? networkArea.value : accountArea.value

function toggle(which: Disclosure) { open.value = open.value === which ? undefined : which }

function close(restoreFocus = false) {
  const previous = open.value
  open.value = undefined
  if (restoreFocus && previous) (previous === 'network' ? networkTrigger.value : accountTrigger.value)?.focus()
}

function chooseNetwork(mode: NetworkPreference) {
  close(true)
  emit('select-network', mode)
}

async function openByArrow(which: Disclosure) {
  open.value = which
  await nextTick()
  if (open.value === which) area(which)?.querySelector<HTMLElement>('.station-dropdown :is(a, button:not(:disabled))')?.focus()
}

function escape(event: KeyboardEvent) {
  if (!open.value) return
  event.preventDefault()
  event.stopPropagation()
  close(true)
}

function outside(event: PointerEvent) {
  if (open.value && event.target instanceof Node && !area(open.value)?.contains(event.target)) close()
}

function leaveMenu(event: FocusEvent, which: Disclosure) {
  // Tab 可以自然离开面板；点另一入口或重新展开时不会保留两组菜单。
  if (open.value === which && event.relatedTarget instanceof Node && !area(which)?.contains(event.relatedTarget)) close()
}

watch(() => props.viewer?.username, () => close(), { flush: 'sync' })
onMounted(() => document.addEventListener('pointerdown', outside))
onUnmounted(() => document.removeEventListener('pointerdown', outside))
</script>

<template>
  <header class="station-header">
    <RouterLink v-if="visibility?.logo !== false || visibility?.name !== false" class="station-brand" to="/" :aria-label="brandName">
      <img v-if="visibility?.logo !== false" :key="currentLogo" :src="currentLogo && failedLogo !== currentLogo ? currentLogo : '/favicon.svg'"
        alt="" width="32" height="32" @error="failedLogo = currentLogo ?? ''" />
      <span v-if="visibility?.name !== false">{{ brandName }}</span>
    </RouterLink>
    <div v-if="navigation" class="station-actions" @keydown.esc="escape">
      <div v-if="viewer && network" ref="networkArea" class="station-disclosure" @focusout="leaveMenu($event, 'network')">
        <button v-if="network.editable" ref="networkTrigger" class="station-trigger network-trigger" type="button"
          :aria-label="`网络模式：${networkLabels[network.choice]}，当前${networkLabels[network.effective]}`"
          :aria-expanded="open === 'network'" :aria-controls="networkId"
          @click="toggle('network')" @keydown.down.prevent="openByArrow('network')">
          {{ networkLabels[network.choice] }}<template v-if="network.choice === 'auto'"> · {{ networkLabels[network.effective] }}</template>
        </button>
        <span v-else class="station-trigger network-trigger" :aria-label="`当前网络：${networkLabels[network.effective]}`">
          {{ networkLabels[network.choice] }}<template v-if="network.choice === 'auto'"> · {{ networkLabels[network.effective] }}</template>
        </span>
        <div v-if="network.editable" v-show="open === 'network'" :id="networkId" class="station-dropdown" role="group" aria-label="网络模式选项">
          <button v-for="mode in modes" :key="mode" type="button" :aria-pressed="mode === network.choice" @click="chooseNetwork(mode)">
            {{ networkLabels[mode] }}
          </button>
        </div>
      </div>
      <span v-else-if="!viewer" class="network-label" aria-label="当前网络：外网">外网</span>
      <div v-if="viewer" ref="accountArea" class="station-disclosure" @focusout="leaveMenu($event, 'account')">
        <button ref="accountTrigger" class="station-trigger avatar-trigger" type="button" aria-label="账号菜单" :title="viewer.username"
          :aria-expanded="open === 'account'" :aria-controls="accountId" @click="toggle('account')" @keydown.down.prevent="openByArrow('account')">
          <StationAvatar :username="viewer.username" :src="viewer.avatarUrl" />
        </button>
        <nav v-show="open === 'account'" :id="accountId" class="station-dropdown" aria-label="账号操作">
          <span class="station-account-name">{{ viewer.username }}</span>
          <RouterLink to="/workspace/layout" @click="close()">布局配置</RouterLink>
          <RouterLink to="/workspace/cards" @click="close()">数据管理</RouterLink>
          <RouterLink to="/workspace/backup" @click="close()">导入与导出</RouterLink>
          <RouterLink to="/workspace/appearance" @click="close()">站点配置</RouterLink>
          <RouterLink to="/workspace/account" @click="close()">账号设置</RouterLink>
          <RouterLink to="/workspace" @click="close()">个人后台</RouterLink>
          <RouterLink v-if="canPublish" to="/?view=public" target="_blank" rel="noopener" @click="close(true)">查看访客页</RouterLink>
          <button type="button" :disabled="signingOut" @click="close(true); emit('logout')">退出登录</button>
        </nav>
      </div>
      <RouterLink v-else class="outline-link" to="/login">登录</RouterLink>
    </div>
    <nav v-else class="station-actions" aria-label="站点信息">
      <RouterLink to="/help">帮助</RouterLink>
      <RouterLink to="/privacy">隐私</RouterLink>
    </nav>
  </header>
</template>

<style scoped>
.station-header { position: relative; z-index: 4; }
.station-actions { margin-inline-start: auto; }
.station-brand img { object-fit: contain; }
.station-disclosure { position: relative; }
.station-trigger { display: inline-flex; justify-content: center; align-items: center; min-height: 40px; padding: 5px 10px;
  white-space: nowrap; border: 1px solid var(--border); border-radius: 9px; color: #30425e; background: #fff; }
button.station-trigger { cursor: pointer; }
button.station-trigger:hover, button.station-trigger[aria-expanded='true'] { border-color: #8a97b1; }
.network-trigger { font-size: .875rem; }
.avatar-trigger { width: 40px; height: 40px; padding: 0; border-radius: 50%; font-weight: 700; color: #3734a6; background: #eef0fe; }
.station-dropdown { position: absolute; inset: calc(100% + 7px) 0 auto auto; display: grid; gap: 3px; min-width: 140px;
  max-width: min(220px, calc(100vw - 32px)); padding: 6px; border: 1px solid var(--border); border-radius: 10px;
  background: #fff; box-shadow: 0 7px 22px #23365723; }
.station-dropdown :is(button, a) { display: flex; align-items: center; min-height: 40px; padding: 5px 9px; border: 0;
  border-radius: 6px; color: inherit; background: transparent; font-size: .9rem; text-align: left; text-decoration: none; }
.station-dropdown :is(button, a):hover, .station-dropdown [aria-pressed='true'] { background: #eef0fe; color: #2c2986; }
.station-dropdown [aria-pressed='true'] { font-weight: 700; }
.station-account-name { padding: 5px 9px; color: #4a566d; font-size: .85rem; overflow-wrap: anywhere; }
</style>
