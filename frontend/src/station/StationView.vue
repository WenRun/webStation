<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import type { SessionViewer, StationAppearance, StationCardData, StationLayout } from '../app/api'
import type { AddressChoice, CardNavigation } from '../cards/linkNavigation'
import LinkAddressDialog from './LinkAddressDialog.vue'
import { effectiveNetwork, readNetworkPreference, rememberNetworkPreference, type NetworkPreference, type NetworkStatus } from './network'
import StationGrid from './StationGrid.vue'
import StationBackground from './StationBackground.vue'
import StationHeader from './StationHeader.vue'

const props = defineProps<{ siteName: string; appearance?: StationAppearance; pending: boolean; viewer?: SessionViewer; signingOut?: boolean;
  layout?: StationLayout; cards?: readonly StationCardData[]; lanOrigins?: readonly string[]; navigationEnabled?: boolean; canPublish?: boolean }>()
defineEmits<{ logout: [] }>()
const preference = ref<NetworkPreference>('auto')
const address = shallowRef<{ choice: AddressChoice; trigger: HTMLElement }>()

watch(() => props.viewer?.username, username => {
  // 必须先有当前会话身份才能恢复偏好；离开个人视图立刻清除未完成的地址选择。
  address.value = undefined
  preference.value = username ? readNetworkPreference(username) : 'auto'
}, { immediate: true, flush: 'sync' })

const network = computed<NetworkStatus | undefined>(() => props.viewer ? {
  choice: preference.value,
  effective: effectiveNetwork(preference.value, window.location.origin, props.lanOrigins ?? []),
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
    <div class="page-width station-page">
      <StationHeader :name="siteName" :logo-url="appearance?.logoUrl" :visibility="appearance?.visibility" :viewer="viewer" :signing-out="signingOut" :network="network" :can-publish="canPublish" navigation
        @select-network="selectNetwork" @logout="$emit('logout')" />
      <main id="main-content" tabindex="-1" aria-label="导航" :aria-busy="pending">
        <StationGrid v-if="layout?.items.length && cards" :layout="layout" :cards="cards" :navigation="navigation" label="导航卡片" />
        <slot />
      </main>
      <footer v-if="appearance?.visibility?.filings && appearance.filings.length" class="station-filings" aria-label="站点备案">
        <template v-for="(filing, i) in appearance.filings" :key="i">
          <a v-if="filing.url" :href="filing.url" target="_blank" rel="noopener noreferrer">{{ filing.label }}</a>
          <span v-else>{{ filing.label }}</span>
        </template>
      </footer>
    </div>
    <LinkAddressDialog v-if="address" :choice="address.choice" @dismiss="dismissAddress" />
  </div>
</template>

<style scoped>
.station-shell { container-type: inline-size; min-height: 100vh; position: relative; isolation: isolate; }
.station-filings { display: flex; flex-wrap: wrap; justify-content: center; gap: 8px 22px; padding: 16px 0;
  font-size: .82rem; overflow-wrap: anywhere; }
/* 用容器而非浏览器窗口计算页边距，让宽屏里的手机预览和手机首页一致。 */
.station-page { padding-inline: clamp(16px, 4cqi, 48px); }
.station-page :deep(.station-actions) { gap: clamp(8px, 3cqi, 18px); }
</style>
