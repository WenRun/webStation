<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import { loadHome } from '../app/api'
import { announceSessionChange, useSessionRead, useSignOut } from '../app/session'
import StationView from '../station/StationView.vue'

const route = useRoute()
const publicOnly = computed(() => route.query.view === 'public')
const { value: home, error, pending, refresh } = useSessionRead(signal => loadHome(signal, publicOnly.value))
watch(publicOnly, refresh, { flush: 'sync' })
const { signingOut, signOutFailed, signOut } = useSignOut(() => announceSessionChange())
watch(home, (current) => { document.title = current?.appearance.name ?? 'webStation' })
</script>

<template>
  <StationView :site-name="home?.appearance.name ?? 'webStation'" :pending="pending" :appearance="home?.appearance"
    :viewer="home?.viewer" :layout="home?.layout" :cards="home?.cards" :signing-out="signingOut"
    :can-publish="home?.view === 'personal' && home.canPublish"
    :lan-origins="home?.view === 'personal' ? home.network.lanOrigins : undefined" navigation-enabled @logout="signOut">
    <p v-if="pending" class="sr-only" role="status">正在加载导航</p>
    <section v-else-if="error" class="home-notice" aria-labelledby="load-error">
      <p id="load-error" role="alert">暂时无法加载导航，请稍后重试。</p>
      <button class="button" type="button" @click="refresh">重试</button>
    </section>
    <p v-if="signOutFailed && home?.viewer" class="home-notice form-error" role="alert">暂时无法确认退出，请重试。</p>
  </StationView>
</template>
