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
        <p>注册开放时，可以从登录页创建普通账号，无需邮箱或手机号。登录后进入个人后台的「账号设置」可修改自己的联系资料和密码。</p>
        <p>在「个人后台 → 数据管理」可新建链接卡、按名称和类型查找、修改或删除个人卡片。至少填写一个 HTTP(S) 地址；新卡片需放置并保存后才显示在个人首页。</p>
        <p>打开「个人后台 → 布局配置」可拖动或通过「＋」和属性表单调整 24 列布局。预览不保存；确定后点「保存到首页」。移出不删除卡片资料。当前尚未接入按内外网模式打开链接。</p>
        <p>管理员可在「个人后台 → 站点管理」设置注册开关、内网入口，管理账号状态和会话。暂停注册不影响已有账号登录。</p>
        <p>如需报告部署或隐私问题，请通过站点运营者公布的联系渠道反馈。此开发版本未配置在线反馈入口。</p>
      </template>
      <template v-else-if="page === 'privacy'">
        <p>访客首页不要求登录，注册只使用用户名和密码，不使用第三方资源或分析脚本。</p>
        <p>服务端保存账号名和密码哈希，不保存明文密码。提交登录和退出时使用同站点 Cookie 标识服务器会话并防止跨站请求；退出后会话失效。</p>
        <p>邮箱和手机号可选，仅本人可查看，随时可在账号设置中修改或清空。联系方式不验证归属，不用于登录或找回密码。</p>
        <p>卡片名称、样式和内外网地址保存在个人工作区，仅本人可通过应用访问和删除。布局草稿只保存在当前页面内存；保存后的卡片位置和内容也只在本人视图展示。此阶段不会向访客展示卡片，编辑和预览不会访问链接目标或抓取图标。</p>
        <p>站点管理只显示必要账号信息，不显示私人联系方式或工作区内容。管理变更会记录操作者、动作、时间和结果，不记录密码、会话凭据或资料原文。</p>
        <p>注册和登录入口临时限制尝试次数。站点反向代理可能保留访问日志，由该站点的运营者管理。隐私问题可通过站点运营者公布的联系渠道提出。</p>
      </template>
      <p v-else>该页面没有可用的入口。</p>
      <RouterLink class="outline-link" to="/">返回首页</RouterLink>
    </main>
  </div>
</template>
