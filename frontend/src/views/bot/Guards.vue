<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { Component } from 'vue'
import { useRouter } from 'vue-router'
import {
  ChatRound,
  CircleCheck,
  Connection,
  Headset,
  Lock,
  Microphone,
  Picture,
  Refresh,
  Setting,
  Timer,
  Warning,
} from '@element-plus/icons-vue'
import GuardRing from '@/components/GuardRing.vue'
import { getGuardOverview } from '@/api/guards'
import type { GuardOverview } from '@/api/guards'

const router = useRouter()

const AVATAR_GRADIENTS = [
  'linear-gradient(135deg, #ff4d6d, #ff8fa3)',
  'linear-gradient(135deg, #6ec6e8, #4a8fe7)',
  'linear-gradient(135deg, #4ade80, #22a699)',
  'linear-gradient(135deg, #fbbf24, #f97316)',
  'linear-gradient(135deg, #a78bfa, #6d5bd0)',
  'linear-gradient(135deg, #f472b6, #c084fc)',
]

const overview = ref<GuardOverview | null>(null)
const fetchedAt = ref(0)
const nowTick = ref(Date.now())
const loading = ref(true)
const refreshing = ref(false)
const autoRefresh = ref(true)
const failed = ref(false)
let ticker: number | null = null
let poller: number | null = null

const limits = computed(() => overview.value?.limits ?? null)

interface QuotaView {
  pct: number
  tone: string
  center: string
  sub: string
  disabled: boolean
}

interface GaugeCard {
  key: string
  title: string
  icon: Component
  tone: string
  pct: number
  center: string
  unit: string
  sub: string
  foot: string
}

function formatNumber(n: number): string {
  return (n ?? 0).toLocaleString('zh-CN')
}

function formatClock(ms: number): string {
  if (!ms) return '—'
  return new Date(ms).toLocaleTimeString('zh-CN', { hour12: false })
}

function fmtClock(totalSeconds: number): string {
  const sec = Math.max(0, Math.floor(totalSeconds))
  const m = Math.floor(sec / 60)
  const s = sec % 60
  if (m >= 60) {
    const h = Math.floor(m / 60)
    return `${h}h ${String(m % 60).padStart(2, '0')}m`
  }
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

function gradientFor(seed: number | null | undefined): string {
  const idx = Math.abs(Number(seed) || 0) % AVATAR_GRADIENTS.length
  return AVATAR_GRADIENTS[idx]
}

function initialOf(name: string | null | undefined, fallback = '?'): string {
  const text = (name ?? '').trim()
  return text ? text.slice(0, 1).toUpperCase() : fallback
}

function remainSeconds(ttlSeconds: number): number {
  if (ttlSeconds <= 0) return 0
  const elapsed = Math.floor((nowTick.value - fetchedAt.value) / 1000)
  return Math.max(0, ttlSeconds - elapsed)
}

function quotaView(used: number, limit: number, enabled: boolean): QuotaView {
  if (!enabled) {
    return { pct: 0, tone: 'muted', center: '—', sub: '已关闭', disabled: true }
  }
  if (limit <= 0) {
    return { pct: 0, tone: 'muted', center: '—', sub: `已用 ${formatNumber(used)} · 未设上限`, disabled: false }
  }
  const remaining = Math.max(0, limit - used)
  const pct = Math.round((remaining / limit) * 100)
  const tone = remaining === 0 ? 'danger' : pct <= 20 ? 'warn' : 'ok'
  return {
    pct,
    tone,
    center: formatNumber(remaining),
    sub: `已用 ${formatNumber(used)} / ${formatNumber(limit)}`,
    disabled: false,
  }
}

const liveGroups = computed(() => {
  const data = overview.value
  if (!data) return []
  const L = data.limits
  return data.groups.map((g) => {
    const cooldownRemaining = remainSeconds(g.cooldownTtlSeconds)
    const minuteRemaining = remainSeconds(g.minuteTtlSeconds)
    const chatterRemaining = remainSeconds(g.chatterWindowTtlSeconds)
    const proactiveRemaining = remainSeconds(g.proactiveIntervalTtlSeconds)

    const dailyQuota = quotaView(g.dailyUsed, L.dailyQuota, true)
    const imageQuota = quotaView(g.imagegenUsed, L.imagegenDailyLimit, L.imagegenEnabled)
    const musicQuota = quotaView(g.musicUsed, L.musicDailyLimit, L.musicEnabled)
    const singQuota = quotaView(g.singUsed, L.singDailyLimit, L.singEnabled)

    const minuteFull = L.repliesPerMinute > 0 && g.minuteUsed >= L.repliesPerMinute
    const minutePct = L.repliesPerMinute > 0 ? Math.min(100, Math.round((g.minuteUsed / L.repliesPerMinute) * 100)) : 0
    const minuteTone = minuteFull ? 'danger' : minutePct >= 80 ? 'warn' : 'cyan'

    const cooldownPct = cooldownRemaining > 0
      ? Math.min(100, Math.round((cooldownRemaining / Math.max(1, L.cooldownSeconds)) * 100))
      : 100
    const chatterPct = chatterRemaining > 0
      ? Math.min(100, Math.round((chatterRemaining / Math.max(1, L.chatterDecisionIntervalSeconds)) * 100))
      : 0
    const proactivePct = proactiveRemaining > 0 && L.proactiveEnabled
      ? Math.min(100, Math.round((proactiveRemaining / Math.max(1, L.proactiveMinIntervalMinutes * 60)) * 100))
      : 0

    const dailyExhausted = L.dailyQuota > 0 && g.dailyUsed >= L.dailyQuota
    const imageExhausted = L.imagegenEnabled && L.imagegenDailyLimit > 0 && g.imagegenUsed >= L.imagegenDailyLimit
    const musicExhausted = L.musicEnabled && L.musicDailyLimit > 0 && g.musicUsed >= L.musicDailyLimit
    const singExhausted = L.singEnabled && L.singDailyLimit > 0 && g.singUsed >= L.singDailyLimit

    let status = { tone: 'muted', label: '待命' }
    if (g.dryRun) {
      status = { tone: 'cyan', label: '演练群' }
    } else if (dailyExhausted || imageExhausted || musicExhausted || singExhausted) {
      status = {
        tone: 'danger',
        label: dailyExhausted ? '日配额耗尽' : imageExhausted ? '生图耗尽' : musicExhausted ? '音卡耗尽' : '点唱耗尽',
      }
    } else if (cooldownRemaining > 0) {
      status = { tone: 'warn', label: '冷却中' }
    } else if (minuteFull) {
      status = { tone: 'warn', label: '分钟限流' }
    } else if (L.dailyQuota > 0 && g.dailyUsed / L.dailyQuota >= 0.8) {
      status = { tone: 'warn', label: '额度告急' }
    } else if (
      g.minuteUsed > 0 ||
      g.dailyUsed > 0 ||
      g.imagegenUsed > 0 ||
      g.musicUsed > 0 ||
      g.singUsed > 0 ||
      chatterRemaining > 0 ||
      proactiveRemaining > 0
    ) {
      status = { tone: 'ok', label: '健康' }
    }

    return {
      ...g,
      cooldownRemaining,
      minuteRemaining,
      chatterRemaining,
      proactiveRemaining,
      dailyQuota,
      imageQuota,
      musicQuota,
      singQuota,
      minutePct,
      minuteTone,
      minuteFull,
      cooldownPct,
      chatterPct,
      proactivePct,
      status,
    }
  })
})

const gauges = computed<GaugeCard[]>(() => {
  const data = overview.value
  if (!data) return []
  const L = data.limits
  const groups = liveGroups.value
  const count = groups.length
  const sum = (pick: (g: (typeof groups)[number]) => number) =>
    groups.reduce((acc, g) => acc + pick(g), 0)

  const makeQuota = (
    key: string,
    title: string,
    icon: Component,
    used: number,
    cap: number,
    enabled: boolean,
    foot: string,
  ): GaugeCard => {
    if (!enabled) {
      return { key, title, icon, tone: 'muted', pct: 0, center: '—', unit: '已关闭', sub: '功能未启用', foot }
    }
    if (cap <= 0) {
      return { key, title, icon, tone: 'muted', pct: 0, center: '—', unit: '未设上限', sub: `已用 ${formatNumber(used)}`, foot }
    }
    const remaining = Math.max(0, cap - used)
    const pct = Math.round((remaining / cap) * 100)
    const tone = remaining === 0 ? 'danger' : pct <= 20 ? 'warn' : 'ok'
    return {
      key,
      title,
      icon,
      tone,
      pct,
      center: formatNumber(remaining),
      unit: '剩余',
      sub: `已用 ${formatNumber(used)} / 上限 ${formatNumber(cap)}`,
      foot,
    }
  }

  const dailyUsed = sum((g) => g.dailyUsed)
  const imgUsed = sum((g) => g.imagegenUsed)
  const musicUsed = sum((g) => g.musicUsed)
  const singUsed = sum((g) => g.singUsed)

  const cards: GaugeCard[] = [
    makeQuota('daily', '今日发言配额', ChatRound, dailyUsed, count * L.dailyQuota, L.groupEnabled, `${count} 个群 · 跨天自动归零`),
    makeQuota('imagegen', '生图额度', Picture, imgUsed, count * L.imagegenDailyLimit, L.imagegenEnabled, `provider ${L.imagegenProvider} · 每群 ${L.imagegenDailyLimit}/天`),
    makeQuota('music', '音卡额度', Headset, musicUsed, count * L.musicDailyLimit, L.musicEnabled, `每群 ${L.musicDailyLimit}/天 · 第三方签名`),
    makeQuota('sing', '点唱额度', Microphone, singUsed, count * L.singDailyLimit, L.singEnabled, `每群 ${L.singDailyLimit}/天 · 台式机歌声服务`),
  ]

  let cooling = 0
  let rateLimited = 0
  let exhausted = 0
  let triggered = 0
  for (const g of groups) {
    const dailyEx = L.dailyQuota > 0 && g.dailyUsed >= L.dailyQuota
    const imgEx = L.imagegenEnabled && L.imagegenDailyLimit > 0 && g.imagegenUsed >= L.imagegenDailyLimit
    const musicEx = L.musicEnabled && L.musicDailyLimit > 0 && g.musicUsed >= L.musicDailyLimit
    const singEx = L.singEnabled && L.singDailyLimit > 0 && g.singUsed >= L.singDailyLimit
    const rateFull = L.repliesPerMinute > 0 && g.minuteUsed >= L.repliesPerMinute
    const cool = g.cooldownRemaining > 0
    if (cool) cooling++
    if (rateFull) rateLimited++
    if (dailyEx || imgEx || musicEx || singEx) exhausted++
    if (cool || rateFull || dailyEx || imgEx || musicEx || singEx) triggered++
  }
  const healthy = Math.max(0, count - triggered)
  const healthPct = count > 0 ? Math.round((healthy / count) * 100) : 100
  const guardTone = triggered === 0 ? 'ok' : exhausted > 0 || rateLimited > 0 ? 'danger' : 'warn'
  cards.push({
    key: 'guard',
    title: '防护触发',
    icon: Lock,
    tone: guardTone,
    pct: healthPct,
    center: String(triggered),
    unit: '群触发',
    sub: `健康 ${healthy} / ${count} 群`,
    foot: `冷却 ${cooling} · 限流 ${rateLimited} · 配额耗尽 ${exhausted}`,
  })
  return cards
})

interface AlertItem {
  id: string
  text: string
  tone: 'danger' | 'warn'
}

const alerts = computed<AlertItem[]>(() => {
  const data = overview.value
  if (!data) return []
  const L = data.limits
  const items: AlertItem[] = []
  for (const g of liveGroups.value) {
    const name = g.groupName || `群 ${g.groupId}`
    if (L.dailyQuota > 0 && g.dailyUsed >= L.dailyQuota) {
      items.push({ id: `${g.groupId}-daily`, tone: 'danger', text: `${name} · 今日发言配额耗尽（${g.dailyUsed}/${L.dailyQuota}）` })
    } else if (L.dailyQuota > 0 && g.dailyUsed / L.dailyQuota >= 0.8) {
      items.push({
        id: `${g.groupId}-daily-warn`,
        tone: 'warn',
        text: `${name} · 今日发言配额已用 ${Math.round((g.dailyUsed / L.dailyQuota) * 100)}%（${g.dailyUsed}/${L.dailyQuota}）`,
      })
    }
    if (g.cooldownRemaining > 0) {
      items.push({ id: `${g.groupId}-cd`, tone: 'warn', text: `${name} · 冷却中 剩余 ${fmtClock(g.cooldownRemaining)}` })
    }
    if (L.repliesPerMinute > 0 && g.minuteUsed >= L.repliesPerMinute) {
      items.push({ id: `${g.groupId}-rate`, tone: 'warn', text: `${name} · 分钟限流已满（${g.minuteUsed}/${L.repliesPerMinute}）` })
    }
    if (L.imagegenEnabled && L.imagegenDailyLimit > 0 && g.imagegenUsed >= L.imagegenDailyLimit) {
      items.push({ id: `${g.groupId}-img`, tone: 'warn', text: `${name} · 今日生图额度已用完（${g.imagegenUsed}/${L.imagegenDailyLimit}）` })
    }
    if (L.musicEnabled && L.musicDailyLimit > 0 && g.musicUsed >= L.musicDailyLimit) {
      items.push({ id: `${g.groupId}-music`, tone: 'warn', text: `${name} · 今日音卡额度已用完（${g.musicUsed}/${L.musicDailyLimit}）` })
    }
    if (L.singEnabled && L.singDailyLimit > 0 && g.singUsed >= L.singDailyLimit) {
      items.push({ id: `${g.groupId}-sing`, tone: 'warn', text: `${name} · 今日点唱额度已用完（${g.singUsed}/${L.singDailyLimit}）` })
    }
  }
  const order: Record<string, number> = { danger: 0, warn: 1 }
  return items.sort((a, b) => order[a.tone] - order[b.tone])
})

const livePrivates = computed(() => {
  const data = overview.value
  if (!data) return []
  const L = data.limits
  return data.privates.map((p) => {
    const remaining = remainSeconds(p.minuteTtlSeconds)
    const pct = L.privateRateLimitPerMinute > 0
      ? Math.min(100, Math.round((p.minuteUsed / L.privateRateLimitPerMinute) * 100))
      : 0
    const tone = p.minuteUsed >= L.privateRateLimitPerMinute ? 'danger' : pct >= 80 ? 'warn' : 'cyan'
    return { ...p, remaining, pct, tone }
  })
})

const quietActive = computed(() => {
  const L = limits.value
  if (!L || !L.proactiveEnabled) return false
  const parts = L.proactiveQuietHours.split('-')
  if (parts.length !== 2) return false
  const toMinutes = (text: string) => {
    const [h, m] = text.trim().split(':').map((v) => Number(v))
    return (Number.isFinite(h) ? h : 0) * 60 + (Number.isFinite(m) ? m : 0)
  }
  const start = toMinutes(parts[0])
  const end = toMinutes(parts[1])
  if (start === end) return false
  const d = new Date(nowTick.value)
  const cur = d.getHours() * 60 + d.getMinutes()
  return start < end ? cur >= start && cur < end : cur >= start || cur < end
})

function pctText(value: number): string {
  return `${Math.round(value * 100)}%`
}

async function load(silent = false) {
  if (refreshing.value) return
  if (silent) {
    refreshing.value = true
  } else {
    loading.value = true
  }
  try {
    const data = await getGuardOverview()
    overview.value = data
    fetchedAt.value = Date.now()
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
  ticker = window.setInterval(() => {
    nowTick.value = Date.now()
  }, 500)
  poller = window.setInterval(() => {
    if (autoRefresh.value && !document.hidden) {
      void load(true)
    }
  }, 4000)
})

onBeforeUnmount(() => {
  if (ticker != null) clearInterval(ticker)
  if (poller != null) clearInterval(poller)
})
</script>

<template>
  <div class="guards-page">
    <!-- Hero -->
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">GUARD RADAR · QUOTA &amp; RATE LIMIT</p>
        <h1 class="hero-title">自保雷达</h1>
        <p class="hero-sub">
          实时监测每个群的发言配额、生图 / 音卡额度、冷却、限流与主动说话节流，给账号穿一层防弹衣。
        </p>
      </div>
      <div class="radar" aria-hidden="true">
        <span class="radar-sweep"></span>
        <span class="radar-ring ring-1"></span>
        <span class="radar-ring ring-2"></span>
        <span class="radar-ring ring-3"></span>
        <i class="radar-blip b1"></i>
        <i class="radar-blip b2"></i>
        <i class="radar-blip b3"></i>
        <span class="radar-core"></span>
      </div>
      <div class="hero-side">
        <div class="hero-pills">
          <span class="status-pill" :class="overview?.redisAvailable ? 'ok' : 'warn'">
            <el-icon><Connection /></el-icon>
            <template v-if="overview?.redisAvailable">
              Redis 已连接 · {{ overview.scannedKeys }} 键 · {{ overview.scanCostMs }}ms
            </template>
            <template v-else>Redis 不可用 · 仅显示群档案</template>
          </span>
          <span class="status-pill muted">
            刷新于 {{ formatClock(fetchedAt) }}{{ refreshing ? ' · 扫描中…' : '' }}
          </span>
        </div>
        <div class="hero-actions">
          <button
            type="button"
            class="auto-btn"
            :class="{ active: autoRefresh }"
            @click="autoRefresh = !autoRefresh"
          >
            <i class="auto-dot"></i>
            {{ autoRefresh ? '自动刷新 4s' : '已暂停刷新' }}
          </button>
          <el-button size="small" :icon="Refresh" :loading="refreshing" @click="load(false)">立即刷新</el-button>
        </div>
      </div>
    </section>

    <div v-if="loading && !overview" class="glass-card state">正在扫描 Redis 防护状态…</div>
    <div v-else-if="!overview" class="glass-card state">
      {{ failed ? '读取自保数据失败，请确认后端正在运行' : '暂无数据' }}
    </div>

    <template v-else-if="limits">
      <!-- 告警条 -->
      <section class="alerts-strip" :class="{ calm: alerts.length === 0 }">
        <div class="alerts-title">
          <el-icon><Warning /></el-icon>
          <span>{{ alerts.length ? '需要关注' : '状态正常' }}</span>
          <span v-if="alerts.length" class="alerts-count">{{ alerts.length }}</span>
        </div>
        <div v-if="alerts.length" class="alerts-list">
          <span v-for="a in alerts" :key="a.id" class="alert-chip" :class="a.tone">
            <i></i>{{ a.text }}
          </span>
        </div>
        <span v-else class="calm-text">
          {{ liveGroups.length ? '所有群自保状态健康，暂无冷却 / 限流 / 配额告急' : '还没有群数据，添加群档案或收到群消息后会自动出现' }}
        </span>
      </section>

      <!-- 全局仪表 -->
      <section class="gauges-grid">
        <div v-for="g in gauges" :key="g.key" class="gauge-card glass-card" :class="g.tone">
          <GuardRing :percent="g.pct" :tone="g.tone" :size="84" :stroke="8">
            <div class="gauge-center">
              <span class="gauge-num">{{ g.center }}</span>
              <span class="gauge-unit">{{ g.unit }}</span>
            </div>
          </GuardRing>
          <div class="gauge-info">
            <div class="gauge-title">
              <el-icon><component :is="g.icon" /></el-icon>
              <span>{{ g.title }}</span>
            </div>
            <div class="gauge-sub">{{ g.sub }}</div>
            <div class="gauge-foot">{{ g.foot }}</div>
          </div>
        </div>
      </section>

      <!-- 群聊防护卡 -->
      <section class="groups-section">
        <div class="section-head">
          <div class="section-title">
            <el-icon><Timer /></el-icon>
            <span>群聊防护状态</span>
            <span class="section-sub">{{ liveGroups.length }} 个群 · 倒计时本地秒级跳动</span>
          </div>
          <span class="section-note">数据为只读快照，每 4 秒重新扫描 Redis</span>
        </div>

        <div v-if="liveGroups.length === 0" class="glass-card state">
          还没有群档案或群消息记录——添加群档案或让机器人收到一条群消息后，这里会出现防护卡。
        </div>

        <div v-else class="group-grid">
          <article
            v-for="g in liveGroups"
            :key="g.groupId"
            class="group-card glass-card"
            :class="[g.status.tone, { cooling: g.cooldownRemaining > 0 }]"
          >
            <header class="group-head">
              <div class="group-ident">
                <span class="group-avatar" :style="{ background: gradientFor(g.groupId) }">
                  {{ initialOf(g.groupName, '群') }}
                </span>
                <div class="group-info">
                  <div class="group-title-row">
                    <span class="group-name">{{ g.groupName || `群 ${g.groupId}` }}</span>
                    <span class="status-badge" :class="g.status.tone">
                      <i></i>{{ g.status.label }}
                    </span>
                  </div>
                  <div class="group-tags">
                    <span class="tag mono">{{ g.groupId }}</span>
                    <span v-if="g.presetKey" class="tag">人格 {{ g.presetKey }}</span>
                    <span v-if="g.dryRun" class="tag cyan">dry-run</span>
                    <span v-if="g.voiceAll" class="tag pink">语音全开</span>
                    <span v-else-if="limits.voiceEnabled" class="tag muted">语音按需</span>
                  </div>
                </div>
              </div>

              <div class="cooldown-orb" :class="{ active: g.cooldownRemaining > 0 }">
                <GuardRing
                  :percent="g.cooldownPct"
                  :tone="g.cooldownRemaining > 0 ? 'warn' : 'ok'"
                  :size="58"
                  :stroke="5"
                >
                  <span v-if="g.cooldownRemaining > 0" class="orb-time">{{ fmtClock(g.cooldownRemaining) }}</span>
                  <el-icon v-else class="orb-check"><CircleCheck /></el-icon>
                </GuardRing>
                <span class="orb-label">{{ g.cooldownRemaining > 0 ? '冷却中' : '可发言' }}</span>
              </div>
            </header>

            <div class="quota-row">
              <div class="quota-cell">
                <GuardRing :percent="g.dailyQuota.pct" :tone="g.dailyQuota.tone" :size="82" :stroke="7">
                  <div class="ring-center-text">
                    <span class="ring-num">{{ g.dailyQuota.center }}</span>
                    <span class="ring-unit">剩余</span>
                  </div>
                </GuardRing>
                <div class="quota-name">日发言配额</div>
                <div class="quota-sub">{{ g.dailyQuota.sub }}</div>
              </div>

              <div class="quota-cell" :class="{ dim: g.imageQuota.disabled }">
                <GuardRing :percent="g.imageQuota.pct" :tone="g.imageQuota.tone" :size="82" :stroke="7">
                  <div class="ring-center-text">
                    <span class="ring-num">{{ g.imageQuota.center }}</span>
                    <span class="ring-unit">{{ g.imageQuota.disabled ? '概览' : '剩余' }}</span>
                  </div>
                </GuardRing>
                <div class="quota-name">生图额度</div>
                <div class="quota-sub">{{ g.imageQuota.sub }}</div>
              </div>

              <div class="quota-cell" :class="{ dim: g.musicQuota.disabled }">
                <GuardRing :percent="g.musicQuota.pct" :tone="g.musicQuota.tone" :size="82" :stroke="7">
                  <div class="ring-center-text">
                    <span class="ring-num">{{ g.musicQuota.center }}</span>
                    <span class="ring-unit">{{ g.musicQuota.disabled ? '概览' : '剩余' }}</span>
                  </div>
                </GuardRing>
                <div class="quota-name">音卡额度</div>
                <div class="quota-sub">{{ g.musicQuota.sub }}</div>
              </div>

              <div class="quota-cell" :class="{ dim: g.singQuota.disabled }">
                <GuardRing :percent="g.singQuota.pct" :tone="g.singQuota.tone" :size="82" :stroke="7">
                  <div class="ring-center-text">
                    <span class="ring-num">{{ g.singQuota.center }}</span>
                    <span class="ring-unit">{{ g.singQuota.disabled ? '概览' : '剩余' }}</span>
                  </div>
                </GuardRing>
                <div class="quota-name">点唱额度</div>
                <div class="quota-sub">{{ g.singQuota.sub }}</div>
              </div>
            </div>

            <div class="rails">
              <div class="rail-item">
                <div class="rail-head">
                  <span class="rail-label">分钟限流</span>
                  <span class="rail-value">{{ g.minuteUsed }}<em>/{{ limits.repliesPerMinute }}</em></span>
                </div>
                <div class="rail-bar">
                  <i :class="g.minuteTone" :style="{ width: `${g.minutePct}%` }"></i>
                </div>
                <div class="rail-foot">
                  {{ g.minuteRemaining > 0 ? `窗口重置 ${fmtClock(g.minuteRemaining)}` : '当前分钟无计数' }}
                </div>
              </div>

              <div class="rail-item">
                <div class="rail-head">
                  <span class="rail-label">发言冷却</span>
                  <span class="rail-value" :class="{ hot: g.cooldownRemaining > 0 }">
                    {{ g.cooldownRemaining > 0 ? fmtClock(g.cooldownRemaining) : '就绪' }}
                  </span>
                </div>
                <div class="rail-bar">
                  <i class="warn" :style="{ width: `${g.cooldownRemaining > 0 ? g.cooldownPct : 0}%` }"></i>
                </div>
                <div class="rail-foot">阈值 {{ limits.cooldownSeconds }}s · 发言成功才进入冷却</div>
              </div>

              <div class="rail-item">
                <div class="rail-head">
                  <span class="rail-label">闲聊决策窗口</span>
                  <span class="rail-value" :class="{ violet: g.chatterRemaining > 0 }">
                    {{ g.chatterRemaining > 0 ? fmtClock(g.chatterRemaining) : (limits.chatterEnabled ? '空闲' : '已关闭') }}
                  </span>
                </div>
                <div class="rail-bar">
                  <i class="violet" :style="{ width: `${g.chatterPct}%` }"></i>
                </div>
                <div class="rail-foot">
                  窗口 {{ limits.chatterDecisionIntervalSeconds }}s · 插话概率 {{ pctText(limits.chatterProbability) }}
                </div>
              </div>

              <div class="rail-item">
                <div class="rail-head">
                  <span class="rail-label">主动说话间隔</span>
                  <span class="rail-value" :class="{ cyan: g.proactiveRemaining > 0 }">
                    {{ g.proactiveRemaining > 0 ? fmtClock(g.proactiveRemaining) : (limits.proactiveEnabled ? '可触发' : '已关闭') }}
                  </span>
                </div>
                <div class="rail-bar">
                  <i class="cyan" :style="{ width: `${g.proactivePct}%` }"></i>
                </div>
                <div class="rail-foot">
                  最小间隔 {{ limits.proactiveMinIntervalMinutes }}min · 定时检查 {{ limits.proactiveCheckSeconds }}s
                </div>
              </div>
            </div>
          </article>
        </div>
      </section>

      <!-- 私聊限流 + 阈值 -->
      <div class="bottom-grid">
        <section class="glass-card private-card">
          <div class="card-head">
            <div class="section-title">
              <el-icon><ChatRound /></el-icon>
              <span>私聊分钟限流</span>
            </div>
            <span class="section-sub">每用户 {{ limits.privateRateLimitPerMinute }} 次/分钟 · 活跃 {{ livePrivates.length }}</span>
          </div>
          <div v-if="!overview.redisAvailable" class="calm-line warn">Redis 不可用，无法读取实时限流状态</div>
          <div v-else-if="livePrivates.length === 0" class="calm-line">最近 60 秒没有私聊消息，限流窗口空闲</div>
          <div v-else class="private-list">
            <div v-for="p in livePrivates" :key="p.userIdMasked" class="private-item">
              <span class="private-user mono">{{ p.userIdMasked }}</span>
              <div class="private-bar">
                <i :class="p.tone" :style="{ width: `${p.pct}%` }"></i>
              </div>
              <span class="private-count">{{ p.minuteUsed }} / {{ limits.privateRateLimitPerMinute }}</span>
              <span class="private-ttl">{{ fmtClock(p.remaining) }}</span>
            </div>
          </div>
        </section>

        <section class="glass-card threshold-card">
          <div class="card-head">
            <div class="section-title">
              <el-icon><Lock /></el-icon>
              <span>当前保护阈值</span>
            </div>
            <button type="button" class="link-btn" @click="router.push('/dashboard/settings')">
              调整阈值
              <el-icon><Setting /></el-icon>
            </button>
          </div>
          <div class="threshold-pills">
            <span class="t-pill"><em>群回复</em><b>{{ limits.groupEnabled ? '开启' : '关闭' }}</b></span>
            <span class="t-pill"><em>分钟限流</em><b>{{ limits.repliesPerMinute }}/min</b></span>
            <span class="t-pill"><em>发言冷却</em><b>{{ limits.cooldownSeconds }}s</b></span>
            <span class="t-pill"><em>日配额</em><b>{{ limits.dailyQuota }}/群</b></span>
            <span class="t-pill">
              <em>生图</em>
              <b>{{ limits.imagegenEnabled ? `${limits.imagegenDailyLimit}/群 · ${limits.imagegenProvider}` : '关闭' }}</b>
            </span>
            <span class="t-pill">
              <em>音卡</em>
              <b>{{ limits.musicEnabled ? `${limits.musicDailyLimit}/群` : '关闭' }}</b>
            </span>
            <span class="t-pill">
              <em>点唱</em>
              <b>{{ limits.singEnabled ? `${limits.singDailyLimit}/群` : '关闭' }}</b>
            </span>
            <span class="t-pill"><em>私聊限流</em><b>{{ limits.privateRateLimitPerMinute }}/min</b></span>
            <span class="t-pill">
              <em>闲聊插话</em>
              <b>{{ limits.chatterEnabled ? `${pctText(limits.chatterProbability)} / 窗口 ${limits.chatterDecisionIntervalSeconds}s` : '关闭' }}</b>
            </span>
            <span class="t-pill" :class="{ hot: quietActive }">
              <em>主动说话</em>
              <b>{{ limits.proactiveEnabled ? `${limits.proactiveMinIntervalMinutes}min · 静默 ${limits.proactiveQuietHours}${quietActive ? '（当前静默）' : ''}` : '关闭' }}</b>
            </span>
            <span class="t-pill">
              <em>语音</em>
              <b>{{ limits.voiceEnabled ? limits.voiceProvider : '关闭' }}</b>
            </span>
            <span class="t-pill"><em>唤醒词</em><b>{{ limits.wakeWords.join(' / ') }}</b></span>
          </div>
          <p class="threshold-note">
            阈值来自配置中心热值，改动对运行中的漏斗即时生效（主动检查周期等 @Scheduled 项需重启）。
          </p>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.guards-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1460px;
  margin: 0 auto;
  width: 100%;
}

.glass-card {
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
  gap: 18px;
  padding: 20px 24px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background:
    radial-gradient(circle at 8% 20%, rgba(110, 198, 232, 0.16), transparent 46%),
    radial-gradient(circle at 92% 75%, rgba(255, 77, 109, 0.13), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero-glow {
  position: absolute;
  inset: -50% 18% auto auto;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle, rgba(167, 139, 250, 0.14), transparent 65%);
  pointer-events: none;
}

.hero-main {
  flex: 1;
  min-width: 0;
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
  line-height: 1.6;
  max-width: 620px;
}

/* 雷达 */
.radar {
  position: relative;
  width: 124px;
  height: 124px;
  flex-shrink: 0;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(110, 198, 232, 0.12) 0%, rgba(110, 198, 232, 0.03) 55%, transparent 70%);
}

.radar-ring {
  position: absolute;
  border-radius: 50%;
  border: 1px solid rgba(110, 198, 232, 0.2);
  pointer-events: none;
}

.radar-ring.ring-1 {
  inset: 0;
}
.radar-ring.ring-2 {
  inset: 18px;
  border-color: rgba(110, 198, 232, 0.16);
}
.radar-ring.ring-3 {
  inset: 38px;
  border-color: rgba(110, 198, 232, 0.13);
}

.radar-sweep {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background: conic-gradient(from 0deg, rgba(110, 198, 232, 0.5), rgba(110, 198, 232, 0.08) 55deg, transparent 95deg);
  -webkit-mask: radial-gradient(circle, transparent 0 8%, #000 9% 100%);
  mask: radial-gradient(circle, transparent 0 8%, #000 9% 100%);
  animation: radar-spin 4.5s linear infinite;
  opacity: 0.8;
}

.radar-core {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 12px;
  height: 12px;
  margin: -6px 0 0 -6px;
  border-radius: 50%;
  background: #6ec6e8;
  box-shadow: 0 0 14px rgba(110, 198, 232, 0.9);
  animation: core-pulse 2s ease-in-out infinite;
}

.radar-blip {
  position: absolute;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #fbbf24;
  box-shadow: 0 0 8px rgba(251, 191, 36, 0.9);
  animation: blip-pulse 2.4s ease-in-out infinite;
}

.radar-blip.b1 {
  top: 28%;
  left: 62%;
}
.radar-blip.b2 {
  top: 62%;
  left: 26%;
  animation-delay: 0.8s;
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.9);
}
.radar-blip.b3 {
  top: 72%;
  left: 68%;
  animation-delay: 1.5s;
}

@keyframes radar-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes core-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.55;
    transform: scale(0.8);
  }
}

@keyframes blip-pulse {
  0%,
  100% {
    opacity: 0.35;
    transform: scale(0.8);
  }
  50% {
    opacity: 1;
    transform: scale(1.25);
  }
}

.hero-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 10px;
  flex-shrink: 0;
}

.hero-pills {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 6px;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: #9a9ab0;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.04);
  border-radius: 999px;
  padding: 4px 10px;
  white-space: nowrap;
}

.status-pill.ok {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.28);
  background: rgba(74, 222, 128, 0.08);
}

.status-pill.warn {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.28);
  background: rgba(251, 191, 36, 0.08);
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
  animation: core-pulse 2s ease-in-out infinite;
}

/* ---------- Alerts ---------- */
.alerts-strip {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 11px 16px;
  border-radius: 14px;
  background: rgba(251, 191, 36, 0.06);
  border: 1px solid rgba(251, 191, 36, 0.22);
}

.alerts-strip.calm {
  background: rgba(74, 222, 128, 0.055);
  border-color: rgba(74, 222, 128, 0.2);
}

.alerts-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  font-weight: 600;
  color: #fcd34d;
  white-space: nowrap;
}

.alerts-strip.calm .alerts-title {
  color: #86efac;
}

.alerts-count {
  background: rgba(251, 191, 36, 0.2);
  border-radius: 999px;
  font-size: 10px;
  padding: 0 6px;
  line-height: 16px;
}

.alerts-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.alert-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(15, 15, 30, 0.45);
  color: #e2e2f0;
}

.alert-chip i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #fbbf24;
  box-shadow: 0 0 6px rgba(251, 191, 36, 0.8);
}

.alert-chip.danger {
  border-color: rgba(244, 63, 94, 0.32);
  color: #fecdd3;
}

.alert-chip.danger i {
  background: #fb7185;
  box-shadow: 0 0 6px rgba(251, 113, 133, 0.9);
}

.calm-text {
  font-size: 11.5px;
  color: #9a9ab0;
}

/* ---------- Gauges ---------- */
.gauges-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.gauge-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 15px 16px;
  border-radius: 16px;
  position: relative;
  overflow: hidden;
}

.gauge-card::before {
  content: '';
  position: absolute;
  left: 0;
  top: 14px;
  bottom: 14px;
  width: 3px;
  border-radius: 3px;
  background: #4a4a63;
}

.gauge-card.ok::before {
  background: #4ade80;
}
.gauge-card.cyan::before {
  background: #6ec6e8;
}
.gauge-card.warn::before {
  background: #fbbf24;
}
.gauge-card.danger::before {
  background: #fb7185;
}

.gauge-center {
  display: flex;
  flex-direction: column;
  align-items: center;
  line-height: 1.1;
}

.gauge-num {
  font-size: 18px;
  font-weight: 700;
  color: #f5f5f7;
  font-variant-numeric: tabular-nums;
}

.gauge-unit {
  font-size: 9.5px;
  color: #8e8ea8;
  margin-top: 2px;
}

.gauge-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.gauge-title {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 600;
  color: #e2e2f0;
}

.gauge-title .el-icon {
  color: #6ec6e8;
  font-size: 13px;
}

.gauge-sub {
  font-size: 11px;
  color: #9a9ab0;
  font-variant-numeric: tabular-nums;
}

.gauge-foot {
  font-size: 10px;
  color: #6b6b85;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ---------- Groups ---------- */
.groups-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 0 4px;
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

.section-sub {
  font-size: 11.5px;
  font-weight: 400;
  color: #7c7c96;
}

.section-note {
  font-size: 11px;
  color: #6b6b85;
}

.group-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(460px, 1fr));
  gap: 16px;
}

.group-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  transition: border-color 0.25s ease, box-shadow 0.25s ease;
}

.group-card.warn {
  border-color: rgba(251, 191, 36, 0.28);
  box-shadow: 0 12px 36px -26px rgba(251, 191, 36, 0.7);
}

.group-card.danger {
  border-color: rgba(244, 63, 94, 0.32);
  box-shadow: 0 12px 36px -26px rgba(244, 63, 94, 0.75);
}

.group-card.cooling {
  animation: card-pulse 1.8s ease-in-out infinite;
}

@keyframes card-pulse {
  0%,
  100% {
    box-shadow: 0 12px 36px -26px rgba(251, 191, 36, 0.5);
  }
  50% {
    box-shadow: 0 12px 44px -22px rgba(251, 191, 36, 0.85);
  }
}

.group-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.group-ident {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.group-avatar {
  width: 42px;
  height: 42px;
  border-radius: 13px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  font-weight: 700;
  color: #fff;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.25);
  flex-shrink: 0;
}

.group-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.group-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.group-name {
  font-size: 14px;
  font-weight: 600;
  color: #f5f5f7;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 240px;
}

.status-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 10px;
  font-weight: 600;
  padding: 2px 7px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  color: #b6b6cc;
  background: rgba(255, 255, 255, 0.04);
  white-space: nowrap;
}

.status-badge i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: currentColor;
  box-shadow: 0 0 6px currentColor;
}

.status-badge.ok {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.28);
  background: rgba(74, 222, 128, 0.08);
}

.status-badge.cyan {
  color: #7dd3fc;
  border-color: rgba(110, 198, 232, 0.28);
  background: rgba(110, 198, 232, 0.08);
}

.status-badge.warn {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.28);
  background: rgba(251, 191, 36, 0.08);
}

.status-badge.danger {
  color: #fda4af;
  border-color: rgba(244, 63, 94, 0.32);
  background: rgba(244, 63, 94, 0.1);
}

.group-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.tag {
  font-size: 10px;
  color: #9a9ab0;
  padding: 1px 6px;
  border-radius: 5px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.07);
  line-height: 16px;
}

.tag.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.tag.cyan {
  color: #7dd3fc;
  border-color: rgba(110, 198, 232, 0.24);
  background: rgba(110, 198, 232, 0.07);
}

.tag.pink {
  color: #fda4af;
  border-color: rgba(255, 77, 109, 0.26);
  background: rgba(255, 77, 109, 0.07);
}

.tag.muted {
  color: #6b6b85;
}

.cooldown-orb {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  flex-shrink: 0;
}

.orb-time {
  font-size: 11px;
  font-weight: 700;
  color: #fcd34d;
  font-variant-numeric: tabular-nums;
}

.orb-check {
  font-size: 17px;
  color: #86efac;
}

.orb-label {
  font-size: 9.5px;
  color: #7c7c96;
  white-space: nowrap;
}

.cooldown-orb.active .orb-label {
  color: #fcd34d;
}

.quota-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  padding: 12px 8px 10px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.05);
}

.quota-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 3px;
  min-width: 0;
}

.quota-cell.dim {
  opacity: 0.6;
}

.ring-center-text {
  display: flex;
  flex-direction: column;
  align-items: center;
  line-height: 1.05;
}

.ring-num {
  font-size: 16px;
  font-weight: 700;
  color: #f5f5f7;
  font-variant-numeric: tabular-nums;
}

.ring-unit {
  font-size: 8.5px;
  color: #8e8ea8;
  margin-top: 2px;
}

.quota-name {
  margin-top: 4px;
  font-size: 11.5px;
  font-weight: 600;
  color: #d4d4e3;
}

.quota-sub {
  font-size: 10px;
  color: #7c7c96;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 100%;
}

.rails {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 14px;
}

.rail-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.rail-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px;
}

.rail-label {
  font-size: 11px;
  color: #8e8ea8;
}

.rail-value {
  font-size: 11.5px;
  font-weight: 700;
  color: #d4d4e3;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.rail-value em {
  font-style: normal;
  font-weight: 400;
  color: #7c7c96;
  font-size: 10px;
}

.rail-value.hot {
  color: #fcd34d;
}
.rail-value.violet {
  color: #c4b5fd;
}
.rail-value.cyan {
  color: #7dd3fc;
}

.rail-bar {
  height: 4px;
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.07);
  overflow: hidden;
}

.rail-bar i {
  display: block;
  height: 100%;
  border-radius: 4px;
  background: #6ec6e8;
  transition: width 0.5s ease, background-color 0.3s ease;
}

.rail-bar i.cyan {
  background: #6ec6e8;
}
.rail-bar i.warn {
  background: #fbbf24;
}
.rail-bar i.danger {
  background: #fb7185;
}
.rail-bar i.violet {
  background: #a78bfa;
}

.rail-foot {
  font-size: 10px;
  color: #6b6b85;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ---------- Bottom ---------- */
.bottom-grid {
  display: grid;
  grid-template-columns: minmax(0, 0.82fr) minmax(0, 1.18fr);
  gap: 16px;
  align-items: start;
}

.private-card,
.threshold-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.calm-line {
  font-size: 12px;
  color: #7c7c96;
  padding: 12px 14px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px dashed rgba(255, 255, 255, 0.08);
}

.calm-line.warn {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.25);
  background: rgba(251, 191, 36, 0.06);
}

.private-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.private-item {
  display: flex;
  align-items: center;
  gap: 9px;
}

.private-user {
  font-size: 11px;
  color: #b6b6cc;
  width: 68px;
  flex-shrink: 0;
}

.private-bar {
  flex: 1;
  height: 6px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.07);
  overflow: hidden;
}

.private-bar i {
  display: block;
  height: 100%;
  border-radius: 6px;
  background: #6ec6e8;
  transition: width 0.5s ease;
}

.private-bar i.warn {
  background: #fbbf24;
}
.private-bar i.danger {
  background: #fb7185;
}

.private-count {
  font-size: 11px;
  color: #d4d4e3;
  font-variant-numeric: tabular-nums;
  width: 42px;
  text-align: right;
  flex-shrink: 0;
}

.private-ttl {
  font-size: 10.5px;
  color: #7c7c96;
  font-variant-numeric: tabular-nums;
  width: 40px;
  text-align: right;
  flex-shrink: 0;
}

.link-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  border: 0;
  background: transparent;
  color: #6ec6e8;
  font-size: 11.5px;
  cursor: pointer;
}

.link-btn:hover {
  color: #9bd8ef;
}

.threshold-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.t-pill {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  padding: 4px 9px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.07);
  font-size: 10.5px;
}

.t-pill em {
  font-style: normal;
  color: #7c7c96;
}

.t-pill b {
  color: #d4d4e3;
  font-weight: 600;
}

.t-pill.hot {
  border-color: rgba(167, 139, 250, 0.35);
  background: rgba(167, 139, 250, 0.08);
}

.t-pill.hot b {
  color: #c4b5fd;
}

.threshold-note {
  font-size: 10.5px;
  color: #6b6b85;
  line-height: 1.6;
}

@media (max-width: 1180px) {
  .gauges-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 980px) {
  .radar {
    display: none;
  }
  .hero {
    flex-wrap: wrap;
  }
  .hero-side {
    align-items: flex-start;
    width: 100%;
  }
  .hero-pills {
    justify-content: flex-start;
  }
  .bottom-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .gauges-grid {
    grid-template-columns: 1fr;
  }
  .group-grid {
    grid-template-columns: 1fr;
  }
  .rails {
    grid-template-columns: 1fr;
  }
}
</style>
