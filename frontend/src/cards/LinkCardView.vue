<script setup lang="ts">
import { computed } from 'vue'
import type { EffectiveNetwork } from '../station/network'
import { addressOptions, linkAddresses, type CardNavigation } from './linkNavigation'

const props = defineProps<{ title: string; variant: string; config?: Record<string, unknown>; navigation?: CardNavigation }>()
const addresses = computed(() => linkAddresses(props.config, props.navigation?.personal ?? true))
const target = computed(() => props.navigation && addresses.value[props.navigation.mode])
const dual = computed(() => !!addresses.value.lan && !!addresses.value.wan)
const primary = computed(() => target.value ? 'a' : props.navigation?.personal ? 'button' : 'div')

function choose(event: MouseEvent, missing?: EffectiveNetwork) {
  if (!props.navigation?.personal || !(event.currentTarget instanceof HTMLElement)) return
  props.navigation.chooseAddress({ title: props.title, options: addressOptions(addresses.value), missing }, event.currentTarget)
}
</script>

<template>
  <div class="link-card" :data-style="variant" :class="{ dual }">
    <component :is="primary" class="link-card-main" :href="target" :target="target ? '_blank' : undefined"
      :rel="target ? 'noopener noreferrer' : undefined" :type="primary === 'button' ? 'button' : undefined"
      :aria-haspopup="primary === 'button' ? 'dialog' : undefined"
      @click="primary === 'button' && choose($event, navigation?.mode)">
      <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round">
        <path d="M10 13.5a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1.3 1.3M14 10.5a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1.3-1.3" />
      </svg>
      <strong>{{ title }}</strong>
    </component>
    <button v-if="dual && navigation?.personal" class="address-control" type="button" :aria-label="`选择 ${title} 的地址`"
      aria-haspopup="dialog" @click="choose($event)">···</button>
    <!-- 画布和草稿预览保留相同的卡片与标题布局，但没有任何可跳转元素。 -->
    <span v-else-if="dual" class="address-control" aria-hidden="true">···</span>
  </div>
</template>

<style scoped>
.link-card { display: flex; align-items: center; min-width: 0; min-height: 48px; height: 100%;
  border: 1px solid #c6d0df; border-radius: 12px; background: #f7faff; color: #17263c; }
.link-card[data-style="soft"] { background: #e1edf9; color: #172f57; }
.link-card[data-style="dark"] { background: #27374f; border-color: #27374f; color: #fff; }
.link-card-main { display: flex; align-items: center; align-self: stretch; gap: 10px; flex: 1; min-width: 0; padding: 10px 14px;
  border: 0; border-radius: inherit; background: transparent; color: inherit; font: inherit; text-align: left; text-decoration: none; }
.dual .link-card-main { padding-inline-end: 4px; }
.link-card-main svg { flex-shrink: 0; }
.link-card-main strong { min-width: 0; overflow-wrap: anywhere; line-height: 1.2;
  display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; }
.address-control { display: grid; flex: 0 0 36px; align-self: stretch; place-items: center; margin: 2px; padding: 0; border: 0;
  border-radius: 8px; background: transparent; color: inherit; font-size: 1.15rem; font-weight: 700; }
.link-card :is(a, button) { cursor: pointer; }
.link-card :is(a, button):hover { background: #7d94c21c; }
.link-card :is(a, button):focus-visible { outline: 2px solid currentColor; outline-offset: -3px; }
</style>
