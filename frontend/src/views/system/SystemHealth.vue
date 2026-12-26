<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { Component } from 'vue'
import { useRouter } from 'vue-router'
import {
  ChatDotRound,
  CircleCheck,
  Coin,
  Connection,
  Cpu,
  Headset,
  Microphone,
  Reading,
  Refresh,
  Setting,
  Warning,
} from '@element-plus/icons-vue'
import { getSystemHealth } from '@/api/systemHealth'
import type { SystemHealthOverview } from '@/api/systemHealth'

const router = useRouter()

const overview = ref<SystemHealthOverview | null>(null)
const loading = ref(true)
const refreshing = ref(false)
const autoRefresh = ref(true)
const failed = ref(false)
let poller: number | null = null

const bot = computed(() => overview.value?.botLogin ?? null)
const autostart = computed(() => overview.value?.autostart ?? null)

const SERVICE_ICONS: Record<string, Component> = {
  backend: Cpu,
  mysql: Coin,
  redis: Connection,
  onebot: ChatDotRound,
  gptsovits: Headset,
  sing: Microphone,
  rag: Reading,
}

function serviceIcon(key: string): Component {
  return SERVICE_ICONS[key] ?? Cpu
}

function formatTime(ms: number): string {
  if (!ms) return '—'
  return new Date(ms).toLocaleTimeString('zh-CN', { hour12: false })
}

function formatDateTime(ms: number): string {
  if (!ms) return '—'
  return new Date(ms).toLocaleString('zh-CN', { hour12: false })
}

function formatUptime(totalSeconds: number): string {
  const sec = Math.max(0, Math.floor(totalSeconds))
  const d = Math.floor(sec / 86400)
  const h = Math.floor((sec % 86400) / 3600)
  const m = Math.floor((sec % 3600) / 60)
  if (d > 0) return `${d}天 ${h}小时 ${m}分`
  if (h > 0) return `${h}小时 ${m}分`
  return `${m}分 ${sec % 60}秒`
}

function botInitial(): string {
  const name = bot.value?.nickname || bot.value?.accountQq || 'QQ'
  return name.slice(0, 1).toUpperCase()
}

async function load(silent = false) {
  if (refreshing.value) return
  if (silent) {
    refreshing.value = true
  } else {
    loading.value = true
  }
  try {
    overview.value = await getSystemHealth()
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
    refreshing.value = false
  }
}

onMounted(() => {
  void load(false)
  poller = window.setInterval(() => {
    if (autoRefresh.value && !document.hidden) {
      void load(true)
    }
  }, 5000)
})

onBeforeUnmount(() => {
  if (poller != null) clearInterval(poller)
})
</script>

<template>
  <div class="health-page">
    <!-- Hero -->
    <section class="hero" :class="overview?.overallStatus ?? 'up'">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">SYSTEM PULSE · 协议端与运行健康</p>
        <h1 class="hero-title">系统健康</h1>
        <p class="hero-sub">
          一屏体检后端、MySQL、Redis、OneBot / LLBot、QQ 登录态、GPT-SoVITS 与 RAG 向量库；需要扫码时直接在这里亮出二维码。
        </p>
      </div>
      <div class="hero-side">
        <div class="overall-badge" :class="overview?.overallStatus ?? 'up'">
          <span class="beacon"><i></i></span>
          <div>
            <div class="overall-label">{{ overview?.overallLabel ?? '正在体检…' }}</div>
            <div class="overall-sub">
              已运行 {{ overview ? formatUptime(overview.uptimeSeconds) : '—' }} · 刷新于 {{ formatTime(overview?.generatedAt ?? 0) }}
            </div>
          </div>
        </div>
        <div class="hero-actions">
          <button
            type="button"
            class="auto-btn"
            :class="{ active: autoRefresh }"
            @click="autoRefresh = !autoRefresh"
          >
            <i class="auto-dot"></i>{{ autoRefresh ? '自动刷新 5s' : '已暂停刷新' }}
          </button>
          <el-button size="small" :icon="Refresh" :loading="refreshing" @click="load(false)">立即刷新</el-button>
        </div>
      </div>
    </section>

    <div v-if="loading && !overview" class="glass state">正在体检各项服务…</div>
    <div v-else-if="!overview" class="glass state">
      {{ failed ? '无法读取系统健康数据，请确认后端正在运行' : '暂无数据' }}
    </div>

    <template v-else>
      <div class="top-grid">
        <!-- 协议端 / QQ 登录 -->
        <section v-if="bot" class="glass bot-card" :class="{ online: bot.loggedIn, warn: !bot.loggedIn && bot.reachable, down: !bot.loggedIn && !bot.reachable }">
          <div class="card-head">
            <div class="section-title">
              <el-icon><ChatDotRound /></el-icon>
              <span>协议端 / QQ 登录</span>
            </div>
            <span class="state-pill" :class="bot.loggedIn ? 'up' : bot.reachable ? 'degraded' : 'down'">
              <i></i>{{ bot.loggedIn ? '已登录' : bot.reachable ? '等待扫码' : '未连接' }}
            </span>
          </div>

          <!-- 已登录 -->
          <template v-if="bot.loggedIn">
            <div class="bot-hero">
              <span class="bot-avatar">{{ botInitial() }}</span>
              <div class="bot-ident">
                <div class="bot-name">{{ bot.nickname || `QQ ${bot.userId ?? ''}` }}</div>
                <div class="bot-sub">
                  <span class="mono">QQ {{ bot.userId ?? '—' }}</span>
                  <span class="dot-sep">·</span>
                  <span>OneBot API 响应 {{ bot.latencyMs }}ms</span>
                </div>
              </div>
              <a
                v-if="bot.webuiUrl"
                class="link-btn"
                :href="bot.webuiUrl"
                target="_blank"
                rel="noopener"
              >打开 LLBot WebUI</a>
            </div>
            <div class="info-grid">
              <div class="info-item">
                <span class="info-k">OneBot API</span>
                <span class="info-v mono">{{ bot.apiBaseUrl || '—' }}</span>
              </div>
              <div class="info-item">
                <span class="info-k">LLBot WebUI</span>
                <span class="info-v mono">{{ bot.webuiUrl || '—' }}</span>
              </div>
              <div class="info-item">
                <span class="info-k">启动日志</span>
                <span class="info-v mono">{{ bot.logFile || '—' }}</span>
              </div>
              <div class="info-item">
                <span class="info-k">登录状态</span>
                <span class="info-v ok-text">{{ bot.message }}</span>
              </div>
            </div>
            <div class="quick-links">
              <span class="quick-label">快捷入口</span>
              <button type="button" class="quick-link" @click="router.push('/dashboard/live')">实时群聊</button>
              <button type="button" class="quick-link" @click="router.push('/dashboard/decisions')">决策追踪</button>
              <button type="button" class="quick-link" @click="router.push('/dashboard/guards')">自保雷达</button>
              <button type="button" class="quick-link" @click="router.push('/dashboard/settings')">配置中心</button>
            </div>
          </template>

          <!-- 未登录：二维码 / 指引 -->
          <template v-else>
            <div class="login-message" :class="bot.reachable ? 'warn' : 'danger'">
              <el-icon><Warning /></el-icon>
              <span>{{ bot.message }}</span>
            </div>

            <div class="qr-stage">
              <div v-if="bot.qrAvailable && bot.qrImageDataUrl" class="qr-box">
                <img :src="bot.qrImageDataUrl" alt="QQ 登录二维码" class="qr-image" />
                <span class="qr-corner tl"></span>
                <span class="qr-corner tr"></span>
                <span class="qr-corner bl"></span>
                <span class="qr-corner br"></span>
              </div>
              <div v-else class="qr-placeholder" :class="{ stopped: bot.qrStopped }">
                <el-icon><ChatDotRound /></el-icon>
                <span>{{ bot.qrStopped ? '二维码已停止自动刷新' : bot.qrExpired ? '二维码已过期，等待刷新' : '暂无可用二维码' }}</span>
                <small>打开 WebUI 登录页即可查看 / 刷新</small>
              </div>

              <div class="qr-side">
                <div v-if="bot.qrAvailable" class="qr-status ok">
                  <el-icon><CircleCheck /></el-icon>
                  <span>请用手机 QQ 扫码登录（约 2 分钟有效，过期自动刷新）</span>
                </div>
                <div v-if="bot.qrExpiredMessage" class="qr-status warn">
                  <el-icon><Warning /></el-icon>
                  <span>{{ bot.qrExpiredMessage }}</span>
                </div>
                <div v-if="bot.accountQq" class="info-item compact">
                  <span class="info-k">待登录账号</span>
                  <span class="info-v mono">QQ {{ bot.accountQq }}</span>
                </div>
                <div v-if="bot.qrUpdatedAt" class="info-item compact">
                  <span class="info-k">二维码更新于</span>
                  <span class="info-v">{{ formatDateTime(bot.qrUpdatedAt) }}</span>
                </div>
                <div class="qr-actions">
                  <a
                    v-if="bot.webuiUrl"
                    class="primary-link"
                    :href="bot.webuiUrl"
                    target="_blank"
                    rel="noopener"
                  >打开 LLBot WebUI 登录页</a>
                  <a
                    v-if="bot.qrUrl"
                    class="link-btn"
                    :href="bot.qrUrl"
                    target="_blank"
                    rel="noopener"
                  >打开二维码图片</a>
                </div>
              </div>
            </div>

            <div class="info-grid two">
              <div class="info-item">
                <span class="info-k">OneBot API</span>
                <span class="info-v mono">{{ bot.apiBaseUrl || '—' }}</span>
              </div>
              <div class="info-item">
                <span class="info-k">探测耗时</span>
                <span class="info-v">{{ bot.reachable ? `${bot.latencyMs} ms` : '不可达' }}</span>
              </div>
              <div class="info-item">
                <span class="info-k">启动日志</span>
                <span class="info-v mono">{{ bot.logFile || '—' }}</span>
              </div>
              <div class="info-item">
                <span class="info-k">扫码提示</span>
                <span class="info-v">后端控制台也会同步打印二维码</span>
              </div>
            </div>
          </template>
        </section>

        <!-- 服务列表 -->
        <section class="glass services-card">
          <div class="card-head">
            <div class="section-title">
              <el-icon><Cpu /></el-icon>
              <span>依赖服务</span>
            </div>
            <span class="section-note">{{ overview.services.length }} 项探测</span>
          </div>

          <div class="service-list">
            <div
              v-for="svc in overview.services"
              :key="svc.key"
              class="service-row"
              :class="svc.status"
            >
              <span class="svc-icon">
                <el-icon><component :is="serviceIcon(svc.key)" /></el-icon>
              </span>
              <div class="svc-main">
                <div class="svc-head">
                  <span class="svc-name">{{ svc.name }}</span>
                  <span class="svc-status" :class="svc.status">
                    <i></i>{{ svc.statusLabel }}
                  </span>
                  <span v-if="svc.status !== 'disabled'" class="svc-latency">{{ svc.latencyMs }}ms</span>
                </div>
                <div class="svc-detail">{{ svc.detail }}</div>
                <div v-if="svc.endpoint" class="svc-endpoint mono">{{ svc.endpoint }}</div>
              </div>
            </div>
          </div>
        </section>
      </div>

      <!-- 自动拉起 -->
      <section v-if="autostart" class="glass autostart-card">
        <div class="card-head">
          <div class="section-title">
            <el-icon><Setting /></el-icon>
            <span>自动拉起配置</span>
          </div>
          <div class="autostart-actions">
            <span class="config-pill" :class="{ on: autostart.enabled }">
              总开关 {{ autostart.enabled ? '开启' : '关闭' }}
            </span>
            <span class="config-pill" :class="{ on: autostart.botEnabled }">
              协议端自动拉起 {{ autostart.botEnabled ? '开启' : '关闭' }}
            </span>
            <span class="config-pill" :class="{ on: autostart.gptsovitsEnabled }">
              GPT-SoVITS 自动拉起 {{ autostart.gptsovitsEnabled ? '开启' : '关闭' }}
            </span>
            <button type="button" class="link-text" @click="router.push('/dashboard/settings')">去配置中心</button>
          </div>
        </div>
        <div class="autostart-grid">
          <div class="auto-item wide">
            <span class="info-k">协议端启动命令</span>
            <span class="info-v mono">{{ autostart.botCommand || '（未配置）' }}</span>
          </div>
          <div class="auto-item">
            <span class="info-k">启动日志</span>
            <span class="info-v mono">{{ autostart.llbotLogFile }}</span>
          </div>
          <div class="auto-item">
            <span class="info-k">就绪等待超时</span>
            <span class="info-v">{{ autostart.botReadyTimeoutSeconds }} 秒</span>
          </div>
          <div class="auto-item">
            <span class="info-k">扫码提示</span>
            <span class="info-v">控制台 + 本页同步展示</span>
          </div>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.health-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1460px;
  margin: 0 auto;
  width: 100%;
}

.glass {
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(14px);
}

.state {
  color: #9a9ab0;
  font-size: 13px;
  text-align: center;
  padding: 44px 16px;
}

/* ---------- Hero ---------- */
.hero {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 20px 24px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background:
    radial-gradient(circle at 8% 20%, rgba(74, 222, 128, 0.13), transparent 46%),
    radial-gradient(circle at 92% 75%, rgba(110, 198, 232, 0.13), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero.degraded {
  background:
    radial-gradient(circle at 8% 20%, rgba(251, 191, 36, 0.15), transparent 46%),
    radial-gradient(circle at 92% 75%, rgba(255, 77, 109, 0.1), transparent 48%),
    rgba(16, 16, 34, 0.62);
}

.hero.down {
  background:
    radial-gradient(circle at 8% 20%, rgba(244, 63, 94, 0.18), transparent 46%),
    radial-gradient(circle at 92% 75%, rgba(244, 63, 94, 0.1), transparent 48%),
    rgba(16, 16, 34, 0.62);
}

.hero-glow {
  position: absolute;
  inset: -40% auto auto 30%;
  width: 300px;
  height: 300px;
  background: radial-gradient(circle, rgba(110, 198, 232, 0.12), transparent 65%);
  pointer-events: none;
}

.eyebrow {
  font-size: 10.5px;
  letter-spacing: 2.4px;
  font-weight: 600;
  color: #6ec6e8;
  margin-bottom: 6px;
}

.hero-title {
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: #f5f5f7;
  line-height: 1.25;
}

.hero-sub {
  margin-top: 6px;
  font-size: 12.5px;
  color: #9a9ab0;
  line-height: 1.65;
  max-width: 640px;
}

.hero-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 10px;
  flex-shrink: 0;
}

.overall-badge {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 9px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.09);
}

.overall-badge.up {
  border-color: rgba(74, 222, 128, 0.3);
  background: rgba(74, 222, 128, 0.08);
}

.overall-badge.degraded {
  border-color: rgba(251, 191, 36, 0.3);
  background: rgba(251, 191, 36, 0.08);
}

.overall-badge.down {
  border-color: rgba(244, 63, 94, 0.34);
  background: rgba(244, 63, 94, 0.1);
}

.beacon {
  position: relative;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.beacon::before {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.2);
  animation: pulse-ring 2.2s ease-out infinite;
}

.beacon i {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #4ade80;
  box-shadow: 0 0 12px rgba(74, 222, 128, 0.9);
}

.overall-badge.degraded .beacon i {
  background: #fbbf24;
  box-shadow: 0 0 12px rgba(251, 191, 36, 0.9);
}

.overall-badge.down .beacon i {
  background: #fb7185;
  box-shadow: 0 0 12px rgba(251, 113, 133, 0.9);
}

@keyframes pulse-ring {
  0% {
    transform: scale(0.7);
    opacity: 0.9;
  }
  100% {
    transform: scale(1.45);
    opacity: 0;
  }
}

.overall-label {
  font-size: 14px;
  font-weight: 700;
  color: #f5f5f7;
}

.overall-sub {
  font-size: 11px;
  color: #8e8ea8;
  margin-top: 2px;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.auto-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
  font-size: 11px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.auto-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #6b6b85;
}

.auto-btn.active {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.3);
  background: rgba(74, 222, 128, 0.08);
}

.auto-btn.active .auto-dot {
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.8);
  animation: pulse-dot 2s ease-in-out infinite;
}

@keyframes pulse-dot {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.4;
  }
}

/* ---------- Layout ---------- */
.top-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.04fr) minmax(0, 0.96fr);
  gap: 16px;
  align-items: stretch;
}

.bot-card,
.services-card,
.autostart-card {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: #f5f5f7;
}

.section-title .el-icon {
  color: #6ec6e8;
}

.section-note {
  font-size: 11px;
  color: #6b6b85;
}

.state-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  color: #b6b6cc;
  background: rgba(255, 255, 255, 0.04);
}

.state-pill i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.state-pill.up {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.3);
  background: rgba(74, 222, 128, 0.08);
}

.state-pill.up i {
  box-shadow: 0 0 7px rgba(74, 222, 128, 0.9);
}

.state-pill.degraded {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.3);
  background: rgba(251, 191, 36, 0.08);
}

.state-pill.down {
  color: #fda4af;
  border-color: rgba(244, 63, 94, 0.32);
  background: rgba(244, 63, 94, 0.1);
}

.bot-card.online {
  border-color: rgba(74, 222, 128, 0.24);
  box-shadow: 0 12px 36px -28px rgba(74, 222, 128, 0.7);
}

.bot-card.warn {
  border-color: rgba(251, 191, 36, 0.28);
}

.bot-card.down {
  border-color: rgba(244, 63, 94, 0.3);
}

/* 已登录 */
.bot-hero {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.bot-avatar {
  width: 48px;
  height: 48px;
  border-radius: 15px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 19px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.25);
  flex-shrink: 0;
}

.bot-ident {
  flex: 1;
  min-width: 0;
}

.bot-name {
  font-size: 16px;
  font-weight: 700;
  color: #f5f5f7;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bot-sub {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 3px;
  font-size: 11.5px;
  color: #8e8ea8;
}

.dot-sep {
  color: #4a4a63;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.link-btn,
.primary-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 11px;
  border-radius: 9px;
  font-size: 11.5px;
  text-decoration: none;
  cursor: pointer;
  border: 1px solid rgba(110, 198, 232, 0.3);
  background: rgba(110, 198, 232, 0.09);
  color: #9bd8ef;
  transition: all 0.18s ease;
  white-space: nowrap;
}

.link-btn:hover,
.primary-link:hover {
  background: rgba(110, 198, 232, 0.18);
  color: #d4f1fc;
}

.info-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.info-grid.two {
  margin-top: 2px;
}

.info-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 8px 10px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.05);
  min-width: 0;
}

.info-item.compact {
  padding: 6px 9px;
}

.info-k {
  font-size: 10.5px;
  color: #7c7c96;
}

.info-v {
  font-size: 12px;
  color: #e2e2f0;
  word-break: break-all;
  line-height: 1.5;
}

.ok-text {
  color: #86efac;
}

/* 未登录 */
.quick-links {
  margin-top: auto;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding-top: 8px;
  border-top: 1px dashed rgba(255, 255, 255, 0.07);
}

.quick-label {
  font-size: 10.5px;
  color: #6b6b85;
  margin-right: 2px;
}

.quick-link {
  padding: 4px 10px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
  font-size: 11px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.quick-link:hover {
  color: #9bd8ef;
  border-color: rgba(110, 198, 232, 0.35);
  background: rgba(110, 198, 232, 0.08);
}

.login-message {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  padding: 9px 12px;
  border-radius: 10px;
  font-size: 12px;
  line-height: 1.6;
  color: #fde68a;
  background: rgba(251, 191, 36, 0.08);
  border: 1px solid rgba(251, 191, 36, 0.25);
}

.login-message.danger {
  color: #fecdd3;
  background: rgba(244, 63, 94, 0.1);
  border-color: rgba(244, 63, 94, 0.3);
}

.login-message .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}

.qr-stage {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.qr-box {
  position: relative;
  width: 168px;
  height: 168px;
  padding: 8px;
  border-radius: 14px;
  background: #fff;
  flex-shrink: 0;
  box-shadow: 0 12px 32px -16px rgba(0, 0, 0, 0.7);
}

.qr-image {
  width: 100%;
  height: 100%;
  object-fit: contain;
  display: block;
  border-radius: 6px;
}

.qr-corner {
  position: absolute;
  width: 14px;
  height: 14px;
  border: 2px solid #6ec6e8;
}

.qr-corner.tl {
  top: -4px;
  left: -4px;
  border-right: 0;
  border-bottom: 0;
  border-radius: 4px 0 0 0;
}
.qr-corner.tr {
  top: -4px;
  right: -4px;
  border-left: 0;
  border-bottom: 0;
  border-radius: 0 4px 0 0;
}
.qr-corner.bl {
  bottom: -4px;
  left: -4px;
  border-right: 0;
  border-top: 0;
  border-radius: 0 0 0 4px;
}
.qr-corner.br {
  bottom: -4px;
  right: -4px;
  border-left: 0;
  border-top: 0;
  border-radius: 0 0 4px 0;
}

.qr-placeholder {
  width: 168px;
  height: 168px;
  border-radius: 14px;
  border: 1px dashed rgba(255, 255, 255, 0.16);
  background: rgba(255, 255, 255, 0.025);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: #8e8ea8;
  font-size: 11.5px;
  text-align: center;
  padding: 10px;
  flex-shrink: 0;
}

.qr-placeholder.stopped {
  border-color: rgba(251, 191, 36, 0.35);
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.05);
}

.qr-placeholder .el-icon {
  font-size: 30px;
  color: #4a4a63;
}

.qr-placeholder small {
  font-size: 10px;
  color: #6b6b85;
  line-height: 1.5;
}

.qr-side {
  flex: 1;
  min-width: 200px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.qr-status {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 11.5px;
  line-height: 1.6;
  padding: 7px 10px;
  border-radius: 9px;
}

.qr-status.ok {
  color: #86efac;
  background: rgba(74, 222, 128, 0.08);
  border: 1px solid rgba(74, 222, 128, 0.22);
}

.qr-status.warn {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.08);
  border: 1px solid rgba(251, 191, 36, 0.22);
}

.qr-status .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}

.qr-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 2px;
}

/* 服务列表 */
.service-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
}

.service-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 11px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(255, 255, 255, 0.022);
  transition: border-color 0.2s ease;
}

.service-row.up {
  border-color: rgba(74, 222, 128, 0.14);
}

.service-row.degraded {
  border-color: rgba(251, 191, 36, 0.24);
  background: rgba(251, 191, 36, 0.035);
}

.service-row.down {
  border-color: rgba(244, 63, 94, 0.28);
  background: rgba(244, 63, 94, 0.05);
}

.svc-icon {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  color: #6ec6e8;
  background: rgba(110, 198, 232, 0.09);
  border: 1px solid rgba(110, 198, 232, 0.18);
  flex-shrink: 0;
}

.service-row.up .svc-icon {
  color: #86efac;
  background: rgba(74, 222, 128, 0.08);
  border-color: rgba(74, 222, 128, 0.2);
}

.service-row.degraded .svc-icon {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.08);
  border-color: rgba(251, 191, 36, 0.22);
}

.service-row.down .svc-icon {
  color: #fda4af;
  background: rgba(244, 63, 94, 0.1);
  border-color: rgba(244, 63, 94, 0.25);
}

.service-row.disabled .svc-icon {
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.03);
  border-color: rgba(255, 255, 255, 0.06);
}

.svc-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.svc-head {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
}

.svc-name {
  font-size: 12.5px;
  font-weight: 600;
  color: #f1f1f7;
}

.svc-status {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 10px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 5px;
  color: #86efac;
  background: rgba(74, 222, 128, 0.1);
}

.svc-status i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
}

.svc-status.degraded {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.1);
}

.svc-status.down {
  color: #fda4af;
  background: rgba(244, 63, 94, 0.12);
}

.svc-status.disabled {
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.05);
}

.svc-latency {
  margin-left: auto;
  font-size: 10.5px;
  color: #6b6b85;
  font-variant-numeric: tabular-nums;
}

.svc-detail {
  font-size: 11.5px;
  color: #9a9ab0;
  line-height: 1.55;
  word-break: break-word;
}

.svc-endpoint {
  font-size: 10px;
  color: #5e5e78;
  word-break: break-all;
}

/* 自动拉起 */
.autostart-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.config-pill {
  font-size: 10.5px;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(255, 255, 255, 0.03);
  color: #8e8ea8;
}

.config-pill.on {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.25);
  background: rgba(74, 222, 128, 0.07);
}

.link-text {
  border: 0;
  background: transparent;
  color: #6ec6e8;
  font-size: 11.5px;
  cursor: pointer;
  padding: 2px 4px;
}

.link-text:hover {
  color: #9bd8ef;
}

.autostart-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 9px;
}

.auto-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 9px 11px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.05);
  min-width: 0;
}

.auto-item.wide {
  grid-column: span 2;
}

@media (max-width: 1080px) {
  .top-grid {
    grid-template-columns: 1fr;
  }
  .autostart-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .hero {
    flex-direction: column;
    align-items: flex-start;
  }
  .hero-side {
    align-items: flex-start;
  }
}

@media (max-width: 640px) {
  .info-grid {
    grid-template-columns: 1fr;
  }
  .autostart-grid {
    grid-template-columns: 1fr;
  }
  .auto-item.wide {
    grid-column: span 1;
  }
}
</style>
