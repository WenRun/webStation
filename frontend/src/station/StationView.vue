<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import type { ClientNetwork, SessionViewer, StationAppearance, StationCardData, StationLayout } from '../app/api'
import type { AddressChoice, CardNavigation } from '../cards/linkNavigation'
import LinkAddressDialog from './LinkAddressDialog.vue'
import { effectiveNetwork, readNetworkPreference, rememberNetworkPreference, type Latency, type NetworkPreference, type NetworkStatus } from './network'
import StationGrid from './StationGrid.vue'
import StationBackground from './StationBackground.vue'
import StationHeader from './StationHeader.vue'
import '../styles/home.css'

const props = defineProps<{ siteName: string; appearance?: StationAppearance; pending: boolean; viewer?: SessionViewer; signingOut?: boolean;
  layout?: StationLayout; cards?: readonly StationCardData[]; clientNetwork?: ClientNetwork; latency?: Latency; navigationEnabled?: boolean; canPublish?: boolean }>()
defineEmits<{ logout: []; remeasure: [] }>()
const preference = ref<NetworkPreference>('auto')
const address = shallowRef<{ choice: AddressChoice; trigger: HTMLElement }>()

watch(() => props.viewer?.username, username => {
  // 必须先有当前会话身份才能恢复偏好；离开个人视图立刻清除未完成的地址选择。
  address.value = undefined
  preference.value = username ? readNetworkPreference(username) : 'auto'
}, { immediate: true, flush: 'sync' })

const network = computed<NetworkStatus | undefined>(() => props.viewer ? {
  choice: preference.value,
  effective: effectiveNetwork(preference.value, window.location.hostname, props.clientNetwork),
  editable: props.navigationEnabled === true,
} : undefined)

const navigation = computed<CardNavigation | undefined>(() => props.navigationEnabled ? {
  mode: network.value?.effective ?? 'wan', personal: !!props.viewer,
  chooseAddress: (choice, trigger) => { if (props.viewer) address.value = { choice, trigger } },
} : undefined)

function selectNetwork(mode: NetworkPreference) {
  if (!props.viewer || !props.navigationEnabled) return
  preference.value = mode
  rememberNetworkPreference(props.viewer.username, mode)
}

function dismissAddress() {
  const trigger = address.value?.trigger
  address.value = undefined
  if (trigger?.isConnected) trigger.focus({ preventScroll: true })
}
</script>

<template>
  <div class="station-shell">
    <StationBackground v-if="appearance?.background.images.length" :background="appearance.background" />
    <div class="home-screen">
    <StationHeader :name="siteName" :logo-url="appearance?.logoUrl" :visibility="appearance?.visibility" :viewer="viewer" :signing-out="signingOut"
      :network="network" :latency="latency" :can-publish="canPublish" :pending="pending"
      @select-network="selectNetwork" @remeasure="$emit('remeasure')" @logout="$emit('logout')" />
      <main id="main-content" class="home-body" tabindex="-1" aria-label="导航" :aria-busy="pending">
        <StationGrid v-if="layout?.items.length && cards" :layout="layout" :cards="cards" :navigation="navigation" label="导航卡片" />
        <slot />
      </main>
      <footer v-if="appearance?.visibility?.filings && appearance.filings.length" class="site-filings" aria-label="站点备案">
        <template v-for="(filing, i) in appearance.filings" :key="i">
          <a v-if="filing.url" :href="filing.url" target="_blank" rel="noopener noreferrer">{{ filing.label }}</a>
          <span v-else>{{ filing.label }}</span>
        </template>
      </footer>
    </div>
    <LinkAddressDialog v-if="address" :choice="address.choice" @dismiss="dismissAddress" />
  </div>
</template>
