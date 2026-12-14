<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, useId, watch } from 'vue'
import type { AppearanceVisibility, SessionViewer } from '../app/api'
import SiteBrand from '../app/SiteBrand.vue'
import { safeAssetUrl } from './assetUrls'
import { latencyText, latencyTier, latencyTierLabels, networkLabels, type Latency, type NetworkPreference, type NetworkStatus } from './network'
import StationAvatar from './StationAvatar.vue'

const props = defineProps<{ name: string; logoUrl?: string | null; visibility?: AppearanceVisibility; viewer?: SessionViewer;
  signingOut?: boolean; network?: NetworkStatus; latency?: Latency; canPublish?: boolean; pending?: boolean }>()
const emit = defineEmits<{ logout: []; remeasure: []; 'select-network': [mode: NetworkPreference] }>()
// 角标的可读名称同时说出数值和快慢，颜色不是唯一线索；测不到时改为重试提示。
const latencyTierName = computed(() => props.latency === undefined ? undefined : latencyTier(props.latency))
const latencyLabel = computed(() => props.latency === undefined ? '' : props.latency === 'failed'
  ? '无法测得到站点的响应时间，点击重试'
  : `到站点的响应时间 ${props.latency} 毫秒，${latencyTierLabels[latencyTierName.value!]}，点击重新测量`)
type Disclosure = 'network' | 'account'
const open = ref<Disclosure>()
// 导航显隐只在传入显式开关时生效；站点名称和 Logo 在首屏请求返回前保持传入的默认值。
const brandName = computed(() => props.visibility ? props.name : props.viewer?.siteName ?? props.name)
const currentLogo = computed(() => safeAssetUrl(props.visibility ? props.logoUrl : props.viewer?.siteLogoUrl ?? props.logoUrl))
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
  if (open.value === which) area(which)?.querySelector<HTMLElement>('.header-menu-panel :is(a, button:not(:disabled))')?.focus()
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
  <header class="home-top">
    <SiteBrand :name="brandName" :logo-url="currentLogo" :hide-logo="visibility?.logo === false" :hide-name="visibility?.name === false" />
    <!-- 首屏请求返回前不渲染访客的「登录」入口，避免已登录用户看到访客界面闪现。 -->
    <div v-if="!pending" class="inline home-actions" @keydown.esc="escape">
      <template v-if="viewer">
        <div v-if="network" class="network-control">
          <div ref="networkArea" class="header-menu" @focusout="leaveMenu($event, 'network')">
            <button v-if="network.editable" ref="networkTrigger" class="network-mode-trigger" type="button"
              :aria-label="`网络模式：${networkLabels[network.choice]}，当前${networkLabels[network.effective]}`"
              :aria-expanded="open === 'network'" :aria-controls="networkId"
              @click="toggle('network')" @keydown.down.prevent="openByArrow('network')">
              {{ networkLabels[network.choice] }}
            </button>
            <span v-else class="network-mode-trigger"
              :aria-label="`网络模式：${networkLabels[network.choice]}，当前${networkLabels[network.effective]}`">{{ networkLabels[network.choice] }}</span>
            <div v-if="network.editable" v-show="open === 'network'" :id="networkId" class="header-menu-panel" role="group" aria-label="网络模式选项">
              <button v-for="mode in modes" :key="mode" type="button" :aria-pressed="mode === network.choice" @click="chooseNetwork(mode)">
                {{ networkLabels[mode] }}
              </button>
            </div>
          </div>
          <span class="network-status" :data-tier="latencyTierName" :aria-label="`当前网络：${networkLabels[network.effective]}`">
            {{ networkLabels[network.effective] }}
            <button v-if="latency !== undefined" type="button" class="network-latency" :data-tier="latencyTierName" :aria-label="latencyLabel"
              title="点击重新测量" @click="emit('remeasure')">{{ latencyText(latency) }}</button>
          </span>
        </div>
        <div ref="accountArea" class="header-menu" @focusout="leaveMenu($event, 'account')">
          <button ref="accountTrigger" class="avatar-trigger" type="button" :aria-label="`账号菜单：${viewer.username}`"
            :aria-expanded="open === 'account'" :aria-controls="accountId" @click="toggle('account')" @keydown.down.prevent="openByArrow('account')">
            <StationAvatar :username="viewer.username" :src="viewer.avatarUrl" />
          </button>
          <nav v-show="open === 'account'" :id="accountId" class="header-menu-panel" aria-label="账号操作">
            <RouterLink to="/workspace/layout" @click="close()">布局配置</RouterLink>
            <RouterLink to="/workspace/cards" @click="close()">数据管理</RouterLink>
            <RouterLink to="/workspace/appearance" @click="close()">站点配置</RouterLink>
            <RouterLink to="/workspace/account" @click="close()">账号设置</RouterLink>
            <RouterLink v-if="canPublish" to="/?view=public" target="_blank" rel="noopener" @click="close(true)">查看访客页</RouterLink>
            <button type="button" :disabled="signingOut" @click="close(true); emit('logout')">退出登录</button>
          </nav>
        </div>
      </template>
      <template v-else>
        <span class="network-status" :data-tier="latencyTierName" aria-label="当前网络：外网">外网
          <button v-if="latency !== undefined" type="button" class="network-latency" :data-tier="latencyTierName" :aria-label="latencyLabel"
            title="点击重新测量" @click="emit('remeasure')">{{ latencyText(latency) }}</button>
        </span>
        <RouterLink class="button subtle" to="/login">登录</RouterLink>
      </template>
    </div>
  </header>
</template>
