<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { loadPublicSite } from '../app/api'
import StationHeader from '../station/StationHeader.vue'

const props = defineProps<{ page: 'help' | 'privacy' | 'not-found' }>()
const headings = { help: '使用帮助', privacy: '隐私说明', 'not-found': '页面不存在' }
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
        <p>webStation 用于集中打开常用服务。不登录也可浏览访客首页及站点说明。</p>
        <p>当前支持使用部署者在服务器本地初始化的管理员账号登录和退出，尚未开放自助注册、个人资料编辑或卡片布局。</p>
        <p>如需报告部署或隐私问题，请通过站点运营者公布的联系渠道反馈。此开发版本未配置在线反馈入口。</p>
      </template>
      <template v-else-if="page === 'privacy'">
        <p>访客首页不要求登录，不收集邮箱、手机号、头像或卡片内容，也不使用第三方资源或分析脚本。</p>
        <p>服务端保存账号名和密码哈希，不保存明文密码。提交登录和退出时使用同站点 Cookie 标识服务器会话并防止跨站请求；退出后会话失效。</p>
        <p>登录入口会临时按连接来源与账号限制尝试次数。站点反向代理可能保留访问日志，由该站点的运营者管理。</p>
        <p>本版本没有公开注册、联系方式管理或在线反馈。隐私问题可通过站点运营者公布的联系渠道提出。</p>
      </template>
      <p v-else>该页面没有可用的入口。</p>
      <RouterLink class="outline-link" to="/">返回首页</RouterLink>
    </main>
  </div>
</template>
