import { createRouter, createWebHistory } from 'vue-router'
import HomeView from '../views/HomeView.vue'

// 说明、登录表单和私有入口独立加载，避免占用首页首屏包。
const publicPage = () => import('../views/PublicPage.vue')
// 后台外壳和各页面只在登录后按需加载，首页入口不引用它们。
const workspace = () => import('../workspace/WorkspaceShell.vue')

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: HomeView },
    { path: '/help', component: publicPage, props: { page: 'help' } },
    { path: '/privacy', component: publicPage, props: { page: 'privacy' } },
    { path: '/login', component: () => import('../views/LoginView.vue') },
    { path: '/register', component: () => import('../views/RegisterView.vue') },
    { path: '/workspace', component: workspace, children: [
      { path: '', redirect: { name: 'layout' } },
      { path: 'layout', name: 'layout', component: () => import('../views/LayoutView.vue'),
        meta: { workspace: { title: '布局配置', group: 'workspace' } } },
      { path: 'cards', name: 'cards', component: () => import('../views/CardsView.vue'),
        meta: { workspace: { title: '数据管理', group: 'workspace' } } },
      { path: 'appearance', redirect: { name: 'layout' } },
      { path: 'backup', name: 'backup', component: () => import('../views/BackupView.vue'),
        meta: { workspace: { title: '导入与导出', group: 'settings' } } },
      { path: 'account', name: 'account', component: () => import('../views/AccountView.vue'),
        meta: { workspace: { title: '账号设置', group: 'settings' } } },
      { path: 'admin/guest', name: 'guest-layout', component: () => import('../views/LayoutView.vue'), props: { guest: true },
        meta: { workspace: { title: '访客工作区', group: 'site' } } },
      { path: 'admin/plugins', name: 'plugins', component: () => import('../views/PluginCatalogView.vue'),
        meta: { workspace: { title: '组件库', group: 'site' } } },
      { path: 'admin', name: 'admin', component: () => import('../views/AdminView.vue'),
        meta: { workspace: { title: '站点管理', group: 'site' } } },
    ] },
    { path: '/:pathMatch(.*)*', component: publicPage, props: { page: 'not-found' } },
  ],
  scrollBehavior: () => ({ top: 0 }),
})
