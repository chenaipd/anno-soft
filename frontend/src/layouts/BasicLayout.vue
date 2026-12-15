<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { HomeFilled, ChatDotRound, Microphone, Headset, MagicStick, UserFilled, Picture, Setting, Avatar, ChatLineSquare } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const username = computed(() => userStore.userInfo?.username ?? '未知用户')

function onLogout() {
  userStore.logout()
  router.push('/login')
}
</script>

<template>
  <div class="layout">
    <!-- 全页背景：主页同款 KV 夜景 + 重度压暗（系统页文字密度高，压得比主页重） -->
    <div class="layout-bg" aria-hidden="true"></div>

    <el-container class="layout-container">
      <!-- 侧边栏：玻璃拟态 -->
      <el-aside width="220px" class="aside">
        <RouterLink to="/" class="logo">Anno<span>Soft</span></RouterLink>
        <el-menu :default-active="route.path" router background-color="transparent" text-color="#9a9ab0"
          active-text-color="#ffffff">
          <el-menu-item index="/dashboard/index">
            <el-icon><HomeFilled /></el-icon>
            <span>首页</span>
          </el-menu-item>
          <el-menu-item index="/dashboard/stickers">
            <el-icon><Picture /></el-icon>
            <span>表情包</span>
          </el-menu-item>
          <el-menu-item index="/dashboard/personas">
            <el-icon><Avatar /></el-icon>
            <span>人格预设</span>
          </el-menu-item>
          <el-menu-item index="/dashboard/groups">
            <el-icon><ChatLineSquare /></el-icon>
            <span>群档案</span>
          </el-menu-item>
          <el-menu-item index="/dashboard/settings">
            <el-icon><Setting /></el-icon>
            <span>功能配置</span>
          </el-menu-item>
          <el-menu-item index="/ai-chat">
            <el-icon><ChatDotRound /></el-icon>
            <span>AI 聊天</span>
          </el-menu-item>
          <el-menu-item index="/anon">
            <el-icon><Microphone /></el-icon>
            <span>千早爱音</span>
          </el-menu-item>
          <el-menu-item index="/soyo">
            <el-icon><Headset /></el-icon>
            <span>长崎素世</span>
          </el-menu-item>
          <el-menu-item index="/hotaru">
            <el-icon><MagicStick /></el-icon>
            <span>汐见萤</span>
          </el-menu-item>
        </el-menu>
      </el-aside>

      <el-container>
        <!-- 顶栏：玻璃拟态 -->
        <el-header class="header">
          <div class="header-title">{{ route.meta.title }}</div>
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

/* ---------- 侧边栏 ---------- */
.aside {
  display: flex;
  flex-direction: column;
  background: rgba(255, 255, 255, 0.03);
  border-right: 1px solid rgba(255, 255, 255, 0.06);
  backdrop-filter: blur(12px);
}

/* 品牌 logo：主页同款渐变 */
.logo {
  height: 60px;
  line-height: 60px;
  text-align: center;
  color: #f5f5f7;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 1px;
  text-decoration: none;
}

.logo span {
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.aside :deep(.el-menu) {
  border-right: none;
  padding: 8px;
}

.aside :deep(.el-menu-item) {
  border-radius: 10px;
  margin: 2px 0;
  transition: background-color 0.2s ease, color 0.2s ease;
}

.aside :deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.05);
}

.aside :deep(.el-menu-item.is-active) {
  background: rgba(255, 77, 109, 0.12);
}

/* ---------- 顶栏 ---------- */
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(255, 255, 255, 0.03);
  backdrop-filter: blur(12px);
}

.header-title {
  font-size: 16px;
  font-weight: 500;
}

.header-user {
  display: flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
  color: #9a9ab0;
  transition: color 0.2s ease;
}

.header-user:hover {
  color: #f5f5f7;
}

/* ---------- 内容区 ---------- */
.main {
  overflow-y: auto;
}
</style>
