<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Avatar,
  ChatDotRound,
  ChatLineSquare,
  DataAnalysis,
  Document,
  MagicStick,
  Monitor,
  Picture,
  Reading,
  Setting,
  UserFilled,
} from '@element-plus/icons-vue'
import type { Component } from 'vue'
import { useUserStore } from '@/stores/user'

interface NavItem {
  path: string
  label: string
  icon: Component
}

interface NavGroup {
  label: string
  items: NavItem[]
  dim?: boolean
}

const navGroups: NavGroup[] = [
  {
    label: '运营总览',
    items: [{ path: '/dashboard/index', label: '数据看板', icon: DataAnalysis }],
  },
  {
    label: 'AI 与知识库',
    items: [
      { path: '/dashboard/ai-chat', label: 'AI 聊天', icon: ChatDotRound },
      { path: '/dashboard/knowledge', label: '知识库管理', icon: Reading },
    ],
  },
  {
    label: '机器人治理',
    items: [
      { path: '/dashboard/logs', label: '消息审计', icon: Document },
      { path: '/dashboard/stickers', label: '表情包', icon: Picture },
      { path: '/dashboard/personas', label: '人格预设', icon: Avatar },
      { path: '/dashboard/groups', label: '群档案', icon: ChatLineSquare },
    ],
  },
  {
    label: '系统管理',
    items: [
      { path: '/dashboard/settings', label: '功能配置', icon: Setting },
      { path: '/dashboard/monitor', label: '在线与限流', icon: Monitor },
    ],
  },
]

const extraGroup: NavGroup = {
  label: '扩展展示',
  dim: true,
  items: [{ path: '/dashboard/characters', label: '人物资料', icon: MagicStick }],
}

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const username = computed(() => userStore.userInfo?.username ?? '未知用户')
const groupTitle = computed(() => (route.meta.group as string | undefined) ?? '')

function onLogout() {
  userStore.logout()
  router.push('/login')
}
</script>

<template>
  <div class="layout">
    <!-- 全页背景：暗色渐变 -->
    <div class="layout-bg" aria-hidden="true"></div>

    <el-container class="layout-container">
      <!-- 侧边栏：玻璃拟态分组导航 -->
      <el-aside width="228px" class="aside">
        <RouterLink to="/dashboard/index" class="logo">
          <span class="logo-word">Anno<span>Soft</span></span>
          <span class="logo-badge">OPS</span>
        </RouterLink>

        <div class="nav-scroll">
          <el-menu
            :default-active="route.path"
            router
            background-color="transparent"
            text-color="#9a9ab0"
            active-text-color="#ffffff"
          >
            <div v-for="group in navGroups" :key="group.label" class="menu-group">
              <div class="group-label">{{ group.label }}</div>
              <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path">
                <el-icon><component :is="item.icon" /></el-icon>
                <span>{{ item.label }}</span>
              </el-menu-item>
            </div>
          </el-menu>
        </div>

        <div class="aside-footer">
          <div class="footer-divider"></div>
          <el-menu
            :default-active="route.path"
            router
            background-color="transparent"
            text-color="#6b6b85"
            active-text-color="#d4d4e3"
          >
            <div class="menu-group dim-group">
              <div class="group-label">{{ extraGroup.label }}</div>
              <el-menu-item
                v-for="item in extraGroup.items"
                :key="item.path"
                :index="item.path"
              >
                <el-icon><component :is="item.icon" /></el-icon>
                <span>{{ item.label }}</span>
              </el-menu-item>
            </div>
          </el-menu>
        </div>
      </el-aside>

      <el-container class="right-shell">
        <!-- 顶栏：玻璃拟态 -->
        <el-header class="header">
          <div class="header-crumb">
            <span v-if="groupTitle" class="header-group">{{ groupTitle }}</span>
            <span v-if="groupTitle" class="header-sep">/</span>
            <span class="header-title">{{ route.meta.title }}</span>
          </div>
          <el-dropdown @command="onLogout">
            <span class="header-user">
              <el-icon><UserFilled /></el-icon>
              {{ username }}
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </el-header>

        <!-- 内容区 -->
        <el-main class="main">
          <RouterView />
        </el-main>
      </el-container>
    </el-container>
  </div>
</template>

<style scoped>
.layout {
  height: 100%;
  color: #f5f5f7;
}

.layout-bg {
  position: fixed;
  inset: 0;
  background: linear-gradient(160deg, #101018 0%, #16162a 45%, #101a2c 100%);
  z-index: -1;
}

.layout-bg::after {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(
    180deg,
    rgba(11, 11, 20, 0.88) 0%,
    rgba(11, 11, 20, 0.78) 40%,
    rgba(11, 11, 20, 0.92) 100%
  );
}

.layout-container {
  height: 100%;
  background: transparent;
}

.right-shell {
  min-width: 0;
  height: 100%;
}

/* ---------- 侧边栏 ---------- */
.aside {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: rgba(255, 255, 255, 0.03);
  border-right: 1px solid rgba(255, 255, 255, 0.06);
  backdrop-filter: blur(12px);
}

/* 品牌 logo：主页同款渐变 */
.logo {
  height: 60px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #f5f5f7;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 1px;
  text-decoration: none;
  border-bottom: 1px solid rgba(255, 255, 255, 0.05);
}

.logo-word span {
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.logo-badge {
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 1.5px;
  color: #6ec6e8;
  background: rgba(110, 198, 232, 0.12);
  border: 1px solid rgba(110, 198, 232, 0.25);
  border-radius: 6px;
  padding: 2px 6px;
}

.nav-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 8px 0;
}

.nav-scroll::-webkit-scrollbar {
  width: 4px;
}

.nav-scroll::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.1);
  border-radius: 4px;
}

.aside-footer {
  flex-shrink: 0;
  padding-bottom: 10px;
}

.footer-divider {
  margin: 0 16px 6px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

.menu-group {
  margin-bottom: 10px;
}

.menu-group:last-child {
  margin-bottom: 0;
}

.group-label {
  padding: 6px 14px 4px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 1.2px;
  color: #5e5e78;
  user-select: none;
}

.dim-group .group-label {
  color: #4f4f66;
}

.aside :deep(.el-menu) {
  border-right: none;
  padding: 0 10px;
  background: transparent;
}

.aside :deep(.el-menu-item) {
  height: 40px;
  line-height: 40px;
  border-radius: 10px;
  margin: 2px 0;
  font-size: 13.5px;
  transition: background-color 0.2s ease, color 0.2s ease;
}

.aside :deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.05);
  color: #f5f5f7;
}

.aside :deep(.el-menu-item.is-active) {
  background: rgba(255, 77, 109, 0.14);
  box-shadow: inset 2px 0 0 #ff4d6d;
  color: #ffffff;
}

.dim-group :deep(.el-menu-item.is-active) {
  background: rgba(255, 255, 255, 0.07);
  box-shadow: inset 2px 0 0 #6ec6e8;
}

/* ---------- 顶栏 ---------- */
.header {
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(255, 255, 255, 0.03);
  backdrop-filter: blur(12px);
}

.header-crumb {
  display: flex;
  align-items: center;
  gap: 8px;
}

.header-group {
  font-size: 13px;
  color: #6b6b85;
}

.header-sep {
  color: #4a4a63;
  font-size: 12px;
}

.header-title {
  font-size: 15px;
  font-weight: 600;
  color: #f5f5f7;
}

.header-user {
  display: flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  color: #9a9ab0;
  font-size: 13.5px;
  padding: 6px 10px;
  border-radius: 8px;
  transition: color 0.2s ease, background-color 0.2s ease;
}

.header-user:hover {
  color: #f5f5f7;
  background: rgba(255, 255, 255, 0.05);
}

/* ---------- 内容区 ---------- */
.main {
  overflow-y: auto;
  padding: 20px 24px 28px;
}
</style>
