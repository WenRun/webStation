import { createRouter, createWebHistory } from 'vue-router'
import HomeView from '../views/HomeView.vue'

// 说明、登录表单和私有入口独立加载，避免占用首页首屏包。
const publicPage = () => import('../views/PublicPage.vue')

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: HomeView },
    { path: '/help', component: publicPage, props: { page: 'help' } },
    { path: '/privacy', component: publicPage, props: { page: 'privacy' } },
    { path: '/login', component: () => import('../views/LoginView.vue') },
    { path: '/register', component: () => import('../views/RegisterView.vue') },
    { path: '/workspace', component: () => import('../views/WorkspaceView.vue') },
    { path: '/workspace/layout', component: () => import('../views/LayoutView.vue') },
    { path: '/workspace/cards', component: () => import('../views/CardsView.vue') },
    { path: '/workspace/backup', component: () => import('../views/BackupView.vue') },
    { path: '/workspace/appearance', component: () => import('../views/AppearanceView.vue') },
    { path: '/workspace/account', component: () => import('../views/AccountView.vue') },
    { path: '/workspace/admin/plugins', component: () => import('../views/PluginCatalogView.vue') },
    { path: '/workspace/admin', component: () => import('../views/AdminView.vue') },
    { path: '/:pathMatch(.*)*', component: publicPage, props: { page: 'not-found' } },
  ],
  scrollBehavior: () => ({ top: 0 }),
})
