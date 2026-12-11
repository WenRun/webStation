<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { loadPublicSite } from '../app/api'
import StationHeader from '../station/StationHeader.vue'

const props = defineProps<{ page: 'help' | 'privacy' | 'login' | 'not-found' }>()
const headings = { help: '使用帮助', privacy: '隐私说明', login: '登录', 'not-found': '页面不存在' }
const heading = computed(() => headings[props.page])
const name = ref('webStation')
const request = new AbortController()
watchEffect(() => { document.title = `${heading.value} · ${name.value}` })
onMounted(async () => {
  try {
    const site = await loadPublicSite(request.signal)
    if (!request.signal.aborted) name.value = site.name
  } catch {
    // 即使数据库不可用，帮助和隐私说明仍可阅读。
  }
})
onUnmounted(() => request.abort())
</script>

<template>
  <div class="page-width">
    <StationHeader :name="name" />
    <main id="main-content" class="document-page" tabindex="-1">
      <h1>{{ heading }}</h1>
      <template v-if="page === 'help'">
        <p>webStation 用于集中打开常用服务。当前应用处于工程骨架阶段，首页仅提供只读访客视图，没有可配置的导航卡片。</p>
        <p>管理员由部署者在服务器本地初始化。网页注册、登录、个人工作区及卡片编辑将在后续阶段开放。</p>
        <p>如需报告部署或隐私问题，请通过站点运营者公布的联系渠道反馈。此开发版本未配置在线反馈入口。</p>
      </template>
      <template v-else-if="page === 'privacy'">
        <p>当前访客页面不要求登录，不收集邮箱、手机号、头像或卡片内容，也不使用第三方资源或分析脚本。</p>
        <p>部署者本地初始化管理员时，服务端保存账号名和密码哈希，不保存明文密码。站点反向代理可能保留访问日志，由该站点的运营者管理。</p>
        <p>本版本没有公开注册、联系方式管理或在线反馈。隐私问题可通过站点运营者公布的联系渠道提出。</p>
      </template>
      <p v-else-if="page === 'login'">网页登录尚未开放。当前仅可查看访客首页和站点说明。</p>
      <p v-else>该页面没有可用的入口。</p>
      <RouterLink class="outline-link" to="/">返回首页</RouterLink>
    </main>
  </div>
</template>
