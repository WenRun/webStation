import { createRouter, createWebHistory } from 'vue-router'
import HomeView from '../views/HomeView.vue'

// 帮助、隐私和登录提示独立加载，避免占用首页的首屏包。
const publicPage = () => import('../views/PublicPage.vue')

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', component: HomeView },
    { path: '/help', component: publicPage, props: { page: 'help' } },
    { path: '/privacy', component: publicPage, props: { page: 'privacy' } },
    { path: '/login', component: publicPage, props: { page: 'login' } },
    { path: '/:pathMatch(.*)*', component: publicPage, props: { page: 'not-found' } },
  ],
  scrollBehavior: () => ({ top: 0 }),
})
