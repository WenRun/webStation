<script setup lang="ts">
import { computed } from 'vue'
import StationIcon from '../app/StationIcon.vue'
import type { EffectiveNetwork } from '../station/network'
import { addressOptions, linkAddresses, type CardNavigation } from './linkNavigation'
import '../styles/tile.css'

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
  <!-- 首页、访客页和编辑画布共用的卡片盒子；当前网络下有地址时直接是指向目标的链接。 -->
  <article class="tile link" :class="`style-${variant}`">
    <span class="tile-background" aria-hidden="true"></span>
    <component :is="primary" class="tile-go" :href="target" :target="target ? '_blank' : undefined"
      :rel="target ? 'noopener noreferrer' : undefined" :type="primary === 'button' ? 'button' : undefined"
      :aria-haspopup="primary === 'button' ? 'dialog' : undefined"
      @click="primary === 'button' && choose($event, navigation?.mode)">
      <div class="link-row">
        <span class="tile-icon" aria-hidden="true"><StationIcon name="link" /></span>
        <div class="tile-meta"><strong class="tile-name">{{ title }}</strong></div>
      </div>
    </component>
    <button v-if="dual && navigation?.personal" class="tile-action" type="button" :aria-label="`选择 ${title} 的地址`"
      aria-haspopup="dialog" @click="choose($event)"><StationIcon name="more" /></button>
    <!-- 画布和草稿预览保留相同的卡片布局，但没有任何可跳转或可操作的元素。 -->
    <span v-else-if="dual" class="tile-action" aria-hidden="true"><StationIcon name="more" /></span>
  </article>
</template>
