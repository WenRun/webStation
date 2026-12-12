<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watchEffect } from 'vue'
import { loadPublicSite } from '../app/api'
import StationHeader from '../station/StationHeader.vue'

const props = defineProps<{ page: 'help' | 'privacy' | 'not-found' }>()
const headings = { help: '使用帮助', privacy: '隐私说明', 'not-found': '页面不存在' }
const heading = computed(() => headings[props.page])
const name = ref('webStation')
const logo = ref<string | null>()
const request = new AbortController()
watchEffect(() => { document.title = `${heading.value} · ${name.value}` })
onMounted(async () => {
  try {
    const site = await loadPublicSite(request.signal)
    if (!request.signal.aborted) { name.value = site.name; logo.value = site.logoUrl }
  } catch {
    // 即使数据库不可用，帮助和隐私说明仍可阅读。
  }
})
onUnmounted(() => request.abort())
</script>

<template>
  <div class="page-width">
    <StationHeader :name="name" :logo-url="logo" />
    <main id="main-content" class="document-page" tabindex="-1">
      <h1>{{ heading }}</h1>
      <template v-if="page === 'help'">
        <p>webStation 用于集中打开常用服务。不登录也可浏览管理员发布的卡片及站点说明。已公开但未填写外网地址的卡片只作展示。</p>
        <p>注册开放时，可以从登录页创建普通账号，无需邮箱或手机号。登录后进入个人后台的「账号设置」可修改自己的联系资料和密码，也可选择、预览或移除头像，点击「保存资料」后生效。</p>
        <p>在「个人后台 → 数据管理」可新建链接卡、按名称和类型查找、修改或删除个人卡片。至少填写一个 HTTP(S) 地址；新卡片需放置并保存后才显示在个人首页。管理员下架某一组件后不能再新建，但已有卡片仍可使用。</p>
        <p>打开「个人后台 → 布局配置」可拖动或通过「＋」和属性表单调整 24 列布局。预览不保存；确定后点「保存到首页」。移出不删除卡片资料。</p>
        <p>个人首页点击顶栏网络文字可选「自动」「内网」「外网」。自动只匹配当前打开 webStation 的入口，不判断你的地理位置。当前网络没有对应地址时先提示；双地址卡可点「···」临时选择，不改变全局模式。点头像可打开常用设置和退出入口。未设置头像或图片不可用时会显示首字母。</p>
        <p>登录后从头像菜单打开「站点配置」，可维护站名、Logo、备案及背景。普通账号的设置仅本人可见，可恢复站点默认；访客和登录页使用管理员默认标识。</p>
        <p>从头像菜单打开「导入与导出」可下载个人配置 JSON，或先预检再确认恢复。恢复只替换本人的卡片和布局，恢复后的卡片均为私有。</p>
        <p>指定展示管理员可在数据管理或布局配置设置卡片公开范围，只有已放置且已保存的公开卡片才在访客首页显示。可用「查看访客页」核对；撤回、移出并保存或删除后，访客下次请求不再收到对应卡片。</p>
        <p>管理员可在「个人后台 → 站点管理」设置注册开关、内网入口，管理账号状态和会话。暂停注册不影响已有账号登录。</p>
        <p>管理员可在「站点管理 → 组件库」编辑已发布组件的名称、说明、默认样式和宽高，或上下架组件。默认值只影响新建。</p>
        <p>如需报告部署或隐私问题，请通过站点运营者公布的联系渠道反馈。此开发版本未配置在线反馈入口。</p>
      </template>
      <template v-else-if="page === 'privacy'">
        <p>访客首页不要求登录，注册只使用用户名和密码，不使用第三方资源或分析脚本。</p>
        <p>服务端保存账号名和密码哈希，不保存明文密码。提交登录和退出时使用同站点 Cookie 标识服务器会话并防止跨站请求；退出后会话失效。</p>
        <p>邮箱和手机号可选，仅本人可查看，随时可在账号设置中修改或清空。联系方式不验证归属，不用于登录或找回密码。</p>
        <p>头像和暂存预览只供本人读取，不出现在访客页或管理员账号清单。服务器只保存重编码的缩略图，不保存原件或原始文件名。更换或移除后，旧地址不能继续读取；未绑定与已撤销文件会按规则清理。</p>
        <p>个人 Logo 和背景不向访客或其他账号下发；只有仍被站点默认引用的 Logo 和背景可以公开读取。图片仅使用本地重编码版本。</p>
        <p>卡片资料默认私有，只有本人可编辑和删除。指定展示管理员明确公开且已保存到布局的链接卡会向访客展示名称、样式和外网地址；不发送内网地址、私人布局空位或个人资料。草稿只在当前页面内存，不对访客展示。撤回阻止后续读取，不能收回已被访问者保存的内容。编辑和预览不会访问链接目标或抓取图标。导航链接由浏览器直接打开，站点不代理或探测目标。</p>
        <p>个人备份文件可能包含私人卡片内容和地址，仅本人可下载。恢复预检单限期保存于服务器，成功或过期后会清理暂存内容；下载的文件由本人妥善保管。</p>
        <p>网络模式偏好只按当前站点来源和账号保存在本浏览器，不同步到服务器。这里不会用浏览器存储保存目标地址、布局草稿或会话凭据；访客响应不含内网入口设置。</p>
        <p>站点管理只显示必要账号信息，不显示私人联系方式或工作区内容。管理变更会记录操作者、动作、时间和结果，不记录密码、会话凭据或资料原文。</p>
        <p>注册和登录入口临时限制尝试次数。站点反向代理可能保留访问日志，由该站点的运营者管理。隐私问题可通过站点运营者公布的联系渠道提出。</p>
      </template>
      <p v-else>该页面没有可用的入口。</p>
      <RouterLink class="outline-link" to="/">返回首页</RouterLink>
    </main>
  </div>
</template>
