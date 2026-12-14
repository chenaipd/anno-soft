<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { helloApi } from '@/api/demo'
import type { HelloResult } from '@/api/demo'
import { useUserStore } from '@/stores/user'

const userStore = useUserStore()
const hello = ref<HelloResult | null>(null)
const loading = ref(true)

/** 后端返回的是 LocalDateTime.toString()（ISO），展示成易读的本地格式 */
function formatTime(iso: string): string {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

onMounted(async () => {
  try {
    hello.value = await helloApi()
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="dashboard">
    <!-- 欢迎卡：hero 式排版 -->
    <section class="glass-card welcome-card">
      <p class="kicker">Welcome to</p>
      <h1 class="welcome-title">
        <span class="t-plain">你好，</span><span class="t-anon">{{ userStore.userInfo?.username }}</span>
      </h1>
      <p class="card-sub">这是 AnnoSoft 的基础框架首页</p>
    </section>

    <!-- 连通性卡片 -->
    <section class="glass-card" :class="{ 'reveal-1': true }">
      <div class="card-header">
        <span class="dot" :class="hello ? 'ok' : loading ? '' : 'bad'"></span>
        后端连通性
        <code class="endpoint">/api/demo/hello</code>
      </div>
      <div v-if="loading" class="card-sub">请求中…</div>
      <div v-else-if="hello">
        <p class="hello-msg">{{ hello.message }}</p>
        <p class="card-sub">userId: {{ hello.userId ?? '—' }} · {{ formatTime(hello.time) }}</p>
      </div>
      <div v-else class="card-sub bad-text">请求失败，请检查后端服务</div>
    </section>

    <!-- 快捷入口卡片 -->
    <section class="glass-card reveal-2">
      <div class="card-header">快捷入口</div>
      <RouterLink to="/ai-chat" class="quick-link">
        <span class="quick-dot anon"></span>
        <span class="quick-name">AI 聊天</span>
        <span class="quick-desc">与 AI 流式对话 →</span>
      </RouterLink>
    </section>
  </div>
</template>

<style scoped>
/* 三列玻璃卡片：主页卡片同配方 */
.dashboard {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(300px, 1fr));
  gap: 20px;
  max-width: 1200px;
  /* 宽屏下卡片区域水平居中，避免全部贴左 */
  margin: 0 auto;
  width: 100%;
}

.glass-card {
  padding: 28px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  transition: border-color 0.35s ease, box-shadow 0.35s ease;
  animation: fade-up 0.7s ease both;
}

.glass-card:hover {
  border-color: rgba(255, 255, 255, 0.18);
}

.reveal-1 {
  animation-delay: 0.1s;
}

.reveal-2 {
  animation-delay: 0.2s;
}

/* 欢迎卡 */
.welcome-card {
  grid-column: span 1;
}

.kicker {
  font-size: 12px;
  letter-spacing: 3px;
  text-transform: uppercase;
  color: #6b6b85;
  margin-bottom: 12px;
}

.welcome-title {
  font-size: 26px;
  font-weight: 800;
  letter-spacing: 1px;
  margin-bottom: 10px;
}

.t-plain {
  color: #f5f5f7;
}

/* 用户名：anon 粉渐变 */
.t-anon {
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.card-sub {
  color: #9a9ab0;
  font-size: 13px;
  line-height: 1.8;
}

/* 连通性卡片 */
.card-header {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 600;
  margin-bottom: 14px;
}

.endpoint {
  margin-left: auto;
  font-size: 12px;
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 6px;
  padding: 2px 8px;
}

/* 状态点：绿=通 / 红=失败 / 灰=请求中 */
.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #6b6b85;
}

.dot.ok {
  background: #4ade80;
  box-shadow: 0 0 10px rgba(74, 222, 128, 0.7);
}

.dot.bad {
  background: #ff4d6d;
  box-shadow: 0 0 10px rgba(255, 77, 109, 0.7);
}

.hello-msg {
  font-size: 15px;
  margin-bottom: 8px;
}

.bad-text {
  color: #ff8fab;
}

/* 快捷入口 */
.quick-link {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  margin: 0 -14px;
  border-radius: 12px;
  text-decoration: none;
  transition: background-color 0.2s ease;
}

.quick-link:hover {
  background: rgba(255, 77, 109, 0.08);
}

.quick-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #6b6b85;
}

.quick-dot.anon {
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
}

.quick-name {
  color: #f5f5f7;
  font-size: 14px;
}

.quick-desc {
  margin-left: auto;
  color: #6b6b85;
  font-size: 12px;
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(16px);
  }

  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@media (prefers-reduced-motion: reduce) {
  .glass-card {
    animation: none;
  }
}
</style>
