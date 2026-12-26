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
    // 兼容旧地址：角色图鉴已并入 BasicLayout 侧边栏
    path: '/',
    redirect: '/dashboard/gallery',
  },
  {
    // AI 聊天已并入 BasicLayout（侧边栏保留），旧独立页地址重定向兼容
    path: '/ai-chat',
    redirect: '/dashboard/ai-chat',
  },
  {
    // 兼容旧地址：角色图鉴已并入 BasicLayout 侧边栏
    path: '/characters',
    redirect: '/dashboard/gallery',
  },
  {
    // 兼容旧地址：卡牌图鉴已并入 BasicLayout 侧边栏
    path: '/cards',
    redirect: '/dashboard/cards',
  },
  {
    // 角色主题页已合并为人物资料页（选择器切换），旧地址重定向兼容
    path: '/hotaru',
    redirect: '/dashboard/characters?c=hotaru',
  },
  {
    path: '/anon',
    redirect: '/dashboard/characters?c=anon',
  },
  {
    path: '/soyo',
    redirect: '/dashboard/characters?c=soyo',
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
        meta: { title: '数据看板', group: '运营总览' },
      },
      {
        path: 'insights',
        name: 'botInsights',
        component: () => import('@/views/dashboard/Insights.vue'),
        meta: { title: '群聊洞察', group: '运营总览' },
      },
      {
        path: 'ai-chat',
        name: 'aiChat',
        component: () => import('@/views/ai/Chat.vue'),
        meta: { title: 'AI 聊天', group: 'AI 与知识库' },
      },
      {
        path: 'knowledge',
        name: 'knowledge',
        component: () => import('@/views/knowledge/Knowledge.vue'),
        meta: { title: '知识库管理', group: 'AI 与知识库' },
      },
      {
        path: 'voice',
        name: 'voiceStudio',
        component: () => import('@/views/ai/VoiceStudio.vue'),
        meta: { title: '语音试听', group: 'AI 与知识库' },
      },
      {
        path: 'images',
        name: 'imageGallery',
        component: () => import('@/views/ai/ImageGallery.vue'),
        meta: { title: '生图画廊', group: 'AI 与知识库' },
      },
      {
        path: 'sing',
        name: 'singStudio',
        component: () => import('@/views/ai/SingStudio.vue'),
        meta: { title: '点唱台', group: 'AI 与知识库' },
      },
      {
        path: 'live',
        name: 'botLiveMonitor',
        component: () => import('@/views/bot/LiveMonitor.vue'),
        meta: { title: '实时群聊', group: '机器人治理' },
      },
      {
        path: 'decisions',
        name: 'botDecisions',
        component: () => import('@/views/bot/Decisions.vue'),
        meta: { title: '决策追踪', group: '机器人治理' },
      },
      {
        path: 'sandbox',
        name: 'botSandbox',
        component: () => import('@/views/bot/Sandbox.vue'),
        meta: { title: 'Bot 沙箱', group: '机器人治理' },
      },
      {
        path: 'guards',
        name: 'botGuards',
        component: () => import('@/views/bot/Guards.vue'),
        meta: { title: '自保雷达', group: '机器人治理' },
      },
      {
        path: 'logs',
        name: 'botMessageLogs',
        component: () => import('@/views/bot/MessageLogs.vue'),
        meta: { title: '消息审计', group: '机器人治理' },
      },
      {
        path: 'stickers',
        name: 'botStickers',
        component: () => import('@/views/bot/Stickers.vue'),
        meta: { title: '表情包', group: '机器人治理' },
      },
      {
        path: 'personas',
        name: 'botPersonas',
        component: () => import('@/views/bot/Personas.vue'),
        meta: { title: '人格预设', group: '机器人治理' },
      },
      {
        path: 'groups',
        name: 'botGroupProfiles',
        component: () => import('@/views/bot/GroupProfiles.vue'),
        meta: { title: '群档案', group: '机器人治理' },
      },
      {
        path: 'settings',
        name: 'settings',
        component: () => import('@/views/settings/Settings.vue'),
        meta: { title: '功能配置', group: '系统管理' },
      },
      {
        path: 'monitor',
        name: 'systemMonitor',
        component: () => import('@/views/system/Monitor.vue'),
        meta: { title: '在线与限流', group: '系统管理' },
      },
      {
        path: 'health',
        name: 'systemHealth',
        component: () => import('@/views/system/SystemHealth.vue'),
        meta: { title: '系统健康', group: '系统管理' },
      },
      {
        path: 'gallery',
        name: 'gallery',
        component: () => import('@/views/character/Gallery.vue'),
        meta: { title: '角色图鉴', group: '扩展展示' },
      },
      {
        path: 'cards',
        name: 'cards',
        component: () => import('@/views/character/Cards.vue'),
        meta: { title: '卡牌图鉴', group: '扩展展示' },
      },
      {
        path: 'characters',
        name: 'characters',
        component: () => import('@/views/character/Characters.vue'),
        meta: { title: '人物资料', group: '扩展展示' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard/index',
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
