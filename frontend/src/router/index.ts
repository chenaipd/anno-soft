import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import { useUserStore } from '@/stores/user'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/Login.vue'),
    meta: { title: '登录', public: true },
  },
  {
    // 主页即角色图鉴（全屏暗色页，不套 BasicLayout）
    path: '/',
    name: 'home',
    component: () => import('@/views/character/Gallery.vue'),
    meta: { title: '角色图鉴', public: true },
  },
  {
    // AI 聊天：独立全屏页（主页同款暗色风格），不套 BasicLayout；未加 public 仍受登录守卫保护
    path: '/ai-chat',
    name: 'aiChat',
    component: () => import('@/views/ai/Chat.vue'),
    meta: { title: 'AI 聊天' },
  },
  {
    // 兼容旧地址：图鉴已升级为主页
    path: '/characters',
    redirect: '/',
  },
  {
    // 卡牌图鉴：独立全屏页（主页同款暗色风格），不套 BasicLayout
    path: '/cards',
    name: 'cards',
    component: () => import('@/views/character/Cards.vue'),
    meta: { title: '卡牌图鉴', public: true },
  },
  {
    // 角色主题页：独立全屏页（主页同款暗色风格），不套 BasicLayout；未加 public 仍受登录守卫保护
    path: '/hotaru',
    name: 'hotaru',
    component: () => import('@/views/character/Hotaru.vue'),
    meta: { title: '汐见萤' },
  },
  {
    path: '/anon',
    name: 'anon',
    component: () => import('@/views/character/Anon.vue'),
    meta: { title: '千早爱音' },
  },
  {
    path: '/soyo',
    name: 'soyo',
    component: () => import('@/views/character/Soyo.vue'),
    meta: { title: '长崎素世' },
  },
  {
    path: '/dashboard',
    component: () => import('@/layouts/BasicLayout.vue'),
    redirect: '/dashboard/index',
    children: [
      {
        path: 'index',
        name: 'dashboard',
        component: () => import('@/views/dashboard/Dashboard.vue'),
        meta: { title: '首页' },
      },
      {
        path: 'stickers',
        name: 'botStickers',
        component: () => import('@/views/bot/Stickers.vue'),
        meta: { title: '表情包' },
      },
      {
        path: 'settings',
        name: 'settings',
        component: () => import('@/views/settings/Settings.vue'),
        meta: { title: '功能配置' },
      },
      {
        path: 'personas',
        name: 'botPersonas',
        component: () => import('@/views/bot/Personas.vue'),
        meta: { title: '人格预设' },
      },
      {
        path: 'groups',
        name: 'botGroupProfiles',
        component: () => import('@/views/bot/GroupProfiles.vue'),
        meta: { title: '群档案' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

// 全局守卫：未登录跳转登录页
router.beforeEach((to) => {
  const userStore = useUserStore()
  if (!to.meta.public && !userStore.isLoggedIn()) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} - AnnoSoft` : 'AnnoSoft'
})

export default router
