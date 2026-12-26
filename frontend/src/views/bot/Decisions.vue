<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import {
  Aim,
  ChatRound,
  Clock,
  Cpu,
  Lightning,
  Lock,
  MagicStick,
  Refresh,
  Search,
  Timer,
} from '@element-plus/icons-vue'
import { listDecisions, listLiveGroups, openBotLiveStream } from '@/api/botLive'
import type { DecisionTrace, LiveGroup, ReplyMarkers, TraceLayer } from '@/api/botLive'

const route = useRoute()

const traces = ref<DecisionTrace[]>([])
const groups = ref<LiveGroup[]>([])
const loading = ref(true)
const streamStatus = ref<'connected' | 'reconnecting' | 'closed'>('closed')
const selectedId = ref<string | null>(null)
const followLive = ref(true)
const outcomeFilter = ref('all')
const sourceFilter = ref('all')
const groupFilter = ref<number | null>(null)
const keyword = ref('')
let stopStream: (() => void) | null = null

const OUTCOME_FILTERS = [
  { value: 'all', label: '全部' },
  { value: 'replied', label: '已回复' },
  { value: 'dry_run', label: '演练' },
  { value: 'silent', label: '哨兵沉默' },
  { value: 'blocked', label: '被拦截' },
  { value: 'ignored', label: '未触发' },
  { value: 'error', label: '异常' },
]

const META_LABELS: Record<string, string> = {
  signal: '信号',
  minuteCount: '分钟计数',
  repliesPerMinute: '分钟上限',
  dailyCount: '今日已用',
  dailyQuota: '日配额',
  cooldownSeconds: '冷却阈值',
  cooldownTtlSeconds: '冷却剩余',
  humanMessages: '他人消息',
  minHumanMessages: '条数门槛',
  sinceAssistantSeconds: '距上次发言',
  minIntervalSeconds: '时间门槛',
  windowTtlSeconds: '窗口剩余',
  probability: '插话概率',
  latencyMs: '耗时',
  promptTokens: '输入 token',
  completionTokens: '输出 token',
  totalTokens: '总 token',
  model: '模型',
}

const META_UNITS: Record<string, string> = {
  cooldownSeconds: 's',
  cooldownTtlSeconds: 's',
  sinceAssistantSeconds: 's',
  minIntervalSeconds: 's',
  windowTtlSeconds: 's',
  latencyMs: 'ms',
}

const groupNameMap = computed<Record<number, string>>(() => {
  const map: Record<number, string> = {}
  for (const g of groups.value) {
    if (g.groupName) map[g.groupId] = g.groupName
  }
  return map
})

const groupOptions = computed(() => {
  const ids = new Set<number>()
  for (const t of traces.value) {
    if (t.groupId > 0) ids.add(t.groupId)
  }
  for (const g of groups.value) ids.add(g.groupId)
  return [...ids].map((id) => {
    const fromTrace = traces.value.find((t) => t.groupId === id)?.groupName
    const name = groupNameMap.value[id] || fromTrace || ''
    return { id, label: name ? `${name} · ${id}` : `群 ${id}` }
  })
})

const filteredTraces = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return traces.value.filter((t) => {
    if (!matchesOutcome(t.outcome, outcomeFilter.value)) return false
    if (sourceFilter.value !== 'all' && t.source !== sourceFilter.value) return false
    if (groupFilter.value != null && t.groupId !== groupFilter.value) return false
    if (kw) {
      const hay = `${t.message} ${t.reply ?? ''} ${t.rawReply ?? ''} ${t.senderName} ${groupLabel(t)} ${t.outcomeLabel}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const visibleTraces = computed(() => filteredTraces.value.slice(0, 200))

const selectedTrace = computed<DecisionTrace | null>(() => {
  if (selectedId.value) {
    const hit = traces.value.find((t) => t.id === selectedId.value)
    if (hit) return hit
  }
  return filteredTraces.value[0] ?? null
})

const stats = computed(() => {
  const list = filteredTraces.value
  const total = list.length
  const triggered = list.filter((t) => layerStatus(t, 'trigger') === 'pass').length
  const gatePassed = list.filter((t) => layerStatus(t, 'gate') === 'pass').length
  const reachedAi = list.filter((t) => {
    const status = layerStatus(t, 'sentinel')
    return status !== 'skip'
  }).length
  const replied = list.filter((t) => t.outcome === 'replied').length
  const answered = list.filter((t) => t.outcome === 'replied' || t.outcome === 'dry_run').length
  const silent = list.filter((t) => t.outcome === 'silent').length
  const blocked = list.filter((t) => t.outcome === 'blocked').length
  const ignored = list.filter((t) => t.outcome === 'ignored' || t.outcome === 'disabled').length
  const errored = list.filter((t) => t.outcome === 'error' || t.outcome === 'failed').length
  const latencies = list
    .map((t) => t.latencyMs)
    .filter((v): v is number => v != null && v > 0)
  const avgLatency = latencies.length
    ? Math.round(latencies.reduce((a, b) => a + b, 0) / latencies.length)
    : 0
  const tokens = list.reduce((sum, t) => sum + (t.usage?.totalTokens ?? 0), 0)
  const replyRate = reachedAi > 0 ? Math.round((answered / reachedAi) * 100) : 0
  return { total, triggered, gatePassed, reachedAi, replied, answered, silent, blocked, ignored, errored, avgLatency, tokens, replyRate }
})

const funnelNodes = computed(() => [
  { label: '入站消息', sub: '全部群消息', value: stats.value.total, accent: '#6ec6e8', icon: ChatRound },
  { label: '触发命中', sub: '@ / 回复 / 唤醒词 / 闲聊', value: stats.value.triggered, accent: '#38bdf8', icon: Lightning },
  { label: '过自保闸门', sub: '冷却 / 限流 / 日配额', value: stats.value.gatePassed, accent: '#fbbf24', icon: Lock },
  { label: '进 AI 哨兵', sub: '闲聊节流放行后', value: stats.value.reachedAi, accent: '#a78bfa', icon: Cpu },
  { label: '给出回复', sub: '真实回复 + 演练', value: stats.value.answered, accent: '#4ade80', icon: Aim },
])

const statusText = computed(() => {
  if (streamStatus.value === 'connected') return '实时追踪中'
  if (streamStatus.value === 'reconnecting') return '重连中…'
  return '已断开'
})

function matchesOutcome(outcome: string, filter: string): boolean {
  if (filter === 'all') return true
  if (filter === 'dry_run') return outcome === 'dry_run'
  if (filter === 'replied') return outcome === 'replied'
  if (filter === 'silent') return outcome === 'silent'
  if (filter === 'blocked') return outcome === 'blocked'
  if (filter === 'ignored') return outcome === 'ignored' || outcome === 'disabled'
  if (filter === 'error') return outcome === 'error' || outcome === 'failed'
  return outcome === filter
}

function layerOf(trace: DecisionTrace, key: string): TraceLayer | null {
  return trace.layers.find((l) => l.key === key) ?? null
}

function layerStatus(trace: DecisionTrace, key: string): string {
  return layerOf(trace, key)?.status ?? 'skip'
}

function groupLabel(trace: DecisionTrace): string {
  return trace.groupName || groupNameMap.value[trace.groupId] || `群 ${trace.groupId}`
}

function outcomeTone(outcome: string): string {
  switch (outcome) {
    case 'replied':
    case 'sent':
      return 'ok'
    case 'dry_run':
      return 'cyan'
    case 'silent':
      return 'violet'
    case 'blocked':
      return 'warn'
    case 'failed':
    case 'error':
      return 'danger'
    default:
      return 'muted'
  }
}

function statusTone(status: string): string {
  switch (status) {
    case 'pass':
    case 'reply':
    case 'sent':
      return 'ok'
    case 'block':
    case 'error':
    case 'failed':
      return 'danger'
    case 'silent':
      return 'violet'
    case 'dry_run':
    case 'empty':
      return 'warn'
    default:
      return 'muted'
  }
}

function statusLabel(status: string): string {
  switch (status) {
    case 'pass':
      return '通过'
    case 'block':
      return '拦截'
    case 'skip':
      return '未进入'
    case 'reply':
      return '决定回复'
    case 'silent':
      return '沉默'
    case 'error':
      return '出错'
    case 'sent':
      return '已发送'
    case 'dry_run':
      return '演练'
    case 'failed':
      return '发送失败'
    case 'empty':
      return '空回复'
    default:
      return status
  }
}

function statusGlyph(status: string): string {
  switch (status) {
    case 'pass':
      return '✓'
    case 'block':
    case 'error':
    case 'failed':
      return '✕'
    case 'skip':
      return '–'
    case 'reply':
      return '↩'
    case 'silent':
      return '…'
    case 'sent':
      return '➤'
    case 'dry_run':
      return '◐'
    case 'empty':
      return '∅'
    default:
      return '·'
  }
}

function triggerLabel(signal: string): string {
  switch (signal) {
    case 'AT':
      return '@ 机器人'
    case 'REPLY':
      return '回复 bot'
    case 'WAKE_WORD':
      return '唤醒词'
    case 'CHAT_JOIN':
      return '闲聊插话'
    case 'PROACTIVE':
      return '主动说话'
    default:
      return '未触发'
  }
}

function metaEntries(layer: TraceLayer): { key: string; label: string; value: string }[] {
  const entries: { key: string; label: string; value: string }[] = []
  for (const [k, v] of Object.entries(layer.meta ?? {})) {
    if (v == null || v === '' || k === 'rule') continue
    if (Array.isArray(v) || typeof v === 'object') continue
    const unit = META_UNITS[k] ?? ''
    entries.push({ key: k, label: META_LABELS[k] ?? k, value: `${String(v)}${unit}` })
  }
  return entries
}

function markerChips(markers: ReplyMarkers | null): string[] {
  if (!markers) return []
  const chips: string[] = []
  if (markers.voice) chips.push(markers.emotion ? `语音 · 情绪 ${markers.emotion}` : '语音')
  if (markers.sticker) chips.push('附带表情')
  if (markers.drawPrompt) chips.push(`画图：${markers.drawPrompt}`)
  if (markers.musicQuery) chips.push(`音乐：${markers.musicQuery}`)
  if (markers.singQuery) chips.push(`点唱：${markers.singQuery}`)
  return chips
}

function prettyCq(content: string | null | undefined): string {
  if (!content) return ''
  return content
    .replace(/\[CQ:image,[^\]]*\]/g, '[图片]')
    .replace(/\[CQ:record,[^\]]*\]/g, '[语音]')
    .replace(/\[CQ:video,[^\]]*\]/g, '[视频]')
    .replace(/\[CQ:face,[^\]]*\]/g, '[表情]')
    .replace(/\[CQ:at,[^\]]*?qq=([^,\]]+)[^\]]*\]/g, '@$1 ')
    .replace(/\[CQ:reply,[^\]]*\]/g, '')
    .replace(/\[CQ:[^\]]*\]/g, '')
    .replace(/&amp;/g, '&')
    .replace(/&#91;/g, '[')
    .replace(/&#93;/g, ']')
    .replace(/&#44;/g, ',')
    .trim()
}

function formatClock(ms: number): string {
  const d = new Date(ms)
  return d.toLocaleTimeString('zh-CN', { hour12: false, hour: '2-digit', minute: '2-digit', second: '2-digit' })
}

function formatDateTime(ms: number): string {
  const d = new Date(ms)
  return d.toLocaleString('zh-CN', { hour12: false })
}

function formatLatency(ms: number | null | undefined): string {
  if (ms == null) return '—'
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${ms}ms`
}

function formatNumber(n: number): string {
  return n.toLocaleString('zh-CN')
}

function selectTrace(trace: DecisionTrace) {
  selectedId.value = trace.id
  followLive.value = false
}

function toggleFollowLive() {
  followLive.value = !followLive.value
  if (followLive.value) selectedId.value = null
}

function clearFilters() {
  outcomeFilter.value = 'all'
  sourceFilter.value = 'all'
  groupFilter.value = null
  keyword.value = ''
}

function onLiveDecision(trace: DecisionTrace) {
  if (traces.value.some((t) => t.id === trace.id)) return
  traces.value = [trace, ...traces.value].slice(0, 300)
  if (followLive.value) selectedId.value = null
}

async function load() {
  loading.value = true
  try {
    const [rows, liveGroups] = await Promise.all([
      listDecisions({ limit: 300 }),
      listLiveGroups(50).catch(() => [] as LiveGroup[]),
    ])
    traces.value = rows
    groups.value = liveGroups
    const queryId = typeof route.query.id === 'string' ? route.query.id : ''
    if (queryId && rows.some((t) => t.id === queryId)) {
      selectedId.value = queryId
      followLive.value = false
    }
  } finally {
    loading.value = false
  }
}

function refresh() {
  void load()
}

onMounted(async () => {
  stopStream = openBotLiveStream({
    onDecision: onLiveDecision,
    onStatus: (s) => {
      streamStatus.value = s
    },
  })
  await load()
})

onBeforeUnmount(() => {
  stopStream?.()
  stopStream = null
})
</script>

<template>
  <div class="decisions-page">
    <!-- Hero -->
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">DECISION TRACE · 三层漏斗 X 光</p>
        <h1 class="hero-title">AI 决策追踪</h1>
        <p class="hero-sub">
          每条群消息经过触发过滤 → 自保闸门 → 闲聊节流 → AI 哨兵 → 发送出口的完整判定，实时呈现。
        </p>
      </div>
      <div class="hero-actions">
        <span class="stream-pill" :class="streamStatus">
          <i class="stream-dot"></i>{{ statusText }}
        </span>
        <el-button size="small" :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button>
      </div>
    </section>

    <!-- 漏斗总览 -->
    <section class="glass-card funnel-card">
      <div class="funnel-head">
        <div class="section-title">
          <el-icon><Aim /></el-icon>
          <span>漏斗概览</span>
          <span class="section-sub">当前筛选下 {{ formatNumber(stats.total) }} 条决策</span>
        </div>
        <div class="funnel-summary">
          <span class="summary-pill"><em>回复率</em><b>{{ stats.replyRate }}%</b></span>
          <span class="summary-pill"><em>平均 AI 延迟</em><b>{{ stats.avgLatency ? formatLatency(stats.avgLatency) : '—' }}</b></span>
          <span class="summary-pill"><em>累计 tokens</em><b>{{ formatNumber(stats.tokens) }}</b></span>
        </div>
      </div>

      <div class="funnel-flow">
        <template v-for="(node, idx) in funnelNodes" :key="node.label">
          <div class="funnel-node" :style="{ '--accent': node.accent }">
            <div class="node-head">
              <span class="node-icon"><el-icon><component :is="node.icon" /></el-icon></span>
              <span class="node-value">{{ formatNumber(node.value) }}</span>
            </div>
            <div class="node-label">{{ node.label }}</div>
            <div class="node-sub">{{ node.sub }}</div>
          </div>
          <div v-if="idx < funnelNodes.length - 1" class="funnel-arrow">
            <span class="arrow-line"></span>
            <span class="arrow-drop">
              -{{ formatNumber(Math.max(0, node.value - funnelNodes[idx + 1].value)) }}
            </span>
          </div>
        </template>
      </div>

      <div class="breakdown-row">
        <span class="breakdown-chip ok">已回复 <b>{{ stats.replied }}</b></span>
        <span class="breakdown-chip violet">哨兵沉默 <b>{{ stats.silent }}</b></span>
        <span class="breakdown-chip warn">被拦截 <b>{{ stats.blocked }}</b></span>
        <span class="breakdown-chip muted">未触发 <b>{{ stats.ignored }}</b></span>
        <span class="breakdown-chip danger">异常 <b>{{ stats.errored }}</b></span>
      </div>
    </section>

    <!-- 筛选 -->
    <section class="filter-bar">
      <div class="pill-group">
        <button
          v-for="item in OUTCOME_FILTERS"
          :key="item.value"
          type="button"
          class="filter-pill"
          :class="{ active: outcomeFilter === item.value }"
          @click="outcomeFilter = item.value"
        >
          {{ item.label }}
        </button>
      </div>
      <div class="filter-right">
        <div class="seg-toggle">
          <button type="button" :class="{ active: sourceFilter === 'all' }" @click="sourceFilter = 'all'">全部来源</button>
          <button type="button" :class="{ active: sourceFilter === 'group' }" @click="sourceFilter = 'group'">群消息</button>
          <button type="button" :class="{ active: sourceFilter === 'proactive' }" @click="sourceFilter = 'proactive'">主动说话</button>
        </div>
        <el-select
          v-model="groupFilter"
          placeholder="全部群"
          clearable
          size="small"
          class="group-select"
        >
          <el-option v-for="g in groupOptions" :key="g.id" :label="g.label" :value="g.id" />
        </el-select>
        <div class="search-wrap">
          <el-icon class="search-icon"><Search /></el-icon>
          <input v-model="keyword" class="search-input" placeholder="搜索消息 / 回复 / 发送者" />
        </div>
        <button type="button" class="clear-btn" @click="clearFilters">重置</button>
      </div>
    </section>

    <!-- 主区：列表 + 详情 -->
    <div class="workbench">
      <section class="glass-card list-panel">
        <div class="list-head">
          <div class="section-title">
            <el-icon><Timer /></el-icon>
            <span>决策流</span>
            <span class="section-sub">最新在前 · {{ visibleTraces.length }} 条</span>
          </div>
          <button
            type="button"
            class="follow-btn"
            :class="{ active: followLive }"
            @click="toggleFollowLive"
          >
            <i class="follow-dot"></i>
            {{ followLive ? '跟随实时' : '已锁定' }}
          </button>
        </div>

        <div v-if="loading && traces.length === 0" class="state">加载决策记录…</div>
        <div v-else-if="traces.length === 0" class="state empty-rich">
          <el-icon class="state-icon"><Aim /></el-icon>
          <p class="state-title">还没有决策记录</p>
          <p class="state-sub">
            给机器人发一条群消息，或去 Bot 沙箱模拟一条，这里会实时出现完整的漏斗判定。
          </p>
        </div>
        <div v-else-if="visibleTraces.length === 0" class="state">
          没有符合当前筛选条件的决策
          <button type="button" class="link-btn" @click="clearFilters">清空筛选</button>
        </div>

        <div v-else class="trace-list">
          <button
            v-for="trace in visibleTraces"
            :key="trace.id"
            type="button"
            class="trace-card"
            :class="{ selected: selectedTrace?.id === trace.id }"
            @click="selectTrace(trace)"
          >
            <div class="trace-card-top">
              <span class="outcome-badge" :class="outcomeTone(trace.outcome)">{{ trace.outcomeLabel }}</span>
              <span v-if="trace.source === 'proactive'" class="source-tag proactive">主动</span>
              <span v-if="trace.dryRun" class="source-tag dry">dry-run</span>
              <span class="trace-time">{{ formatClock(trace.time) }}</span>
            </div>
            <div class="trace-sender">
              <span class="sender-name">{{ trace.senderName || '未知' }}</span>
              <span class="sender-group">· {{ groupLabel(trace) }}</span>
            </div>
            <div class="trace-message">{{ prettyCq(trace.message) || '（空消息）' }}</div>
            <div class="trace-card-bottom">
              <span class="trigger-tag">{{ triggerLabel(trace.triggerSignal) }}</span>
              <span class="mini-pipe">
                <i
                  v-for="layer in trace.layers"
                  :key="layer.key"
                  class="mini-dot"
                  :class="[statusTone(layer.status), { halt: layer.key === trace.haltStage }]"
                  :title="`${layer.title}：${layer.detail}`"
                ></i>
              </span>
              <span v-if="trace.latencyMs != null" class="trace-latency">{{ formatLatency(trace.latencyMs) }}</span>
            </div>
          </button>
        </div>
      </section>

      <section class="glass-card detail-panel">
        <template v-if="selectedTrace">
          <header class="detail-head">
            <div class="detail-outcome" :class="outcomeTone(selectedTrace.outcome)">
              <span class="detail-outcome-label">{{ selectedTrace.outcomeLabel }}</span>
              <span class="detail-outcome-sub">{{ groupLabel(selectedTrace) }} · {{ formatDateTime(selectedTrace.time) }}</span>
            </div>
            <div class="detail-id">
              <span class="mono">#{{ selectedTrace.id }}</span>
              <span v-if="selectedTrace.source === 'proactive'" class="source-tag proactive">主动说话</span>
              <span v-if="selectedTrace.dryRun" class="source-tag dry">dry-run</span>
            </div>
          </header>

          <section class="detail-block">
            <h3 class="detail-section-title">入站消息</h3>
            <div class="quote-bubble">
              <div class="quote-meta">
                <span class="quote-sender">{{ selectedTrace.senderName || '未知' }}</span>
                <span class="quote-trigger">{{ triggerLabel(selectedTrace.triggerSignal) }}</span>
              </div>
              <div class="quote-text">{{ prettyCq(selectedTrace.message) || '（空消息）' }}</div>
            </div>
          </section>

          <section class="detail-block">
            <h3 class="detail-section-title">决策流水线</h3>
            <div class="step-list">
              <div
                v-for="(layer, idx) in selectedTrace.layers"
                :key="layer.key"
                class="step"
                :class="[statusTone(layer.status), { halted: layer.key === selectedTrace.haltStage }]"
              >
                <div class="step-rail">
                  <span class="step-glyph">{{ statusGlyph(layer.status) }}</span>
                  <span v-if="idx < selectedTrace.layers.length - 1" class="step-line"></span>
                </div>
                <div class="step-body">
                  <div class="step-head">
                    <span class="step-title">{{ layer.title }}</span>
                    <span class="step-status">{{ statusLabel(layer.status) }}</span>
                  </div>
                  <p class="step-detail">{{ layer.detail }}</p>
                  <div v-if="metaEntries(layer).length" class="step-meta">
                    <span v-for="item in metaEntries(layer)" :key="item.key" class="meta-pill">
                      <span class="meta-k">{{ item.label }}</span>
                      <span class="meta-v">{{ item.value }}</span>
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </section>

          <section v-if="selectedTrace.reply || selectedTrace.rawReply || selectedTrace.error" class="detail-block">
            <h3 class="detail-section-title">模型输出</h3>
            <div v-if="selectedTrace.reply" class="reply-bubble">
              <div class="reply-text">{{ selectedTrace.reply }}</div>
              <div v-if="markerChips(selectedTrace.markers).length" class="marker-chips">
                <span v-for="chip in markerChips(selectedTrace.markers)" :key="chip" class="marker-chip">
                  {{ chip }}
                </span>
              </div>
            </div>
            <div v-if="selectedTrace.error" class="error-box">
              <el-icon><Clock /></el-icon>
              <span>{{ selectedTrace.error }}</span>
            </div>
            <details v-if="selectedTrace.rawReply" class="raw-box">
              <summary>模型原始输出</summary>
              <pre>{{ selectedTrace.rawReply }}</pre>
            </details>
            <div v-if="selectedTrace.usage || selectedTrace.latencyMs != null" class="usage-row">
              <span class="usage-pill">耗时 <b>{{ formatLatency(selectedTrace.latencyMs) }}</b></span>
              <span v-if="selectedTrace.usage?.totalTokens != null" class="usage-pill">
                tokens <b>{{ selectedTrace.usage.totalTokens }}</b>
                <em v-if="selectedTrace.usage.promptTokens != null || selectedTrace.usage.completionTokens != null">
                  （{{ selectedTrace.usage.promptTokens ?? 0 }} + {{ selectedTrace.usage.completionTokens ?? 0 }}）
                </em>
              </span>
              <span v-if="selectedTrace.usage?.model" class="usage-pill">模型 <b>{{ selectedTrace.usage.model }}</b></span>
            </div>
          </section>
        </template>

        <div v-else class="detail-empty">
          <el-icon class="state-icon"><MagicStick /></el-icon>
          <p class="state-title">选择一条决策查看细节</p>
          <p class="state-sub">左侧列表实时流入；也可以去沙箱里模拟一条群消息，马上看到完整流水线。</p>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.decisions-page {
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

/* ---------- Hero ---------- */
.hero {
  position: relative;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 24px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background:
    radial-gradient(circle at 12% 20%, rgba(255, 77, 109, 0.16), transparent 46%),
    radial-gradient(circle at 88% 70%, rgba(110, 198, 232, 0.14), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero-glow {
  position: absolute;
  inset: -40% -10% auto auto;
  width: 360px;
  height: 360px;
  background: radial-gradient(circle, rgba(167, 139, 250, 0.16), transparent 65%);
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
  line-height: 1.6;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.stream-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 999px;
  padding: 5px 11px;
}

.stream-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #6b6b85;
}

.stream-pill.connected {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.28);
  background: rgba(74, 222, 128, 0.08);
}

.stream-pill.connected .stream-dot {
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.85);
  animation: pulse 2s ease-in-out infinite;
}

.stream-pill.reconnecting {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.28);
  background: rgba(251, 191, 36, 0.08);
}

.stream-pill.reconnecting .stream-dot {
  background: #fbbf24;
}

@keyframes pulse {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.4;
  }
}

/* ---------- Funnel ---------- */
.funnel-card {
  padding: 18px 22px 16px;
}

.funnel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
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

.funnel-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.summary-pill {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.07);
  font-size: 11.5px;
}

.summary-pill em {
  font-style: normal;
  color: #7c7c96;
}

.summary-pill b {
  color: #f5f5f7;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.funnel-flow {
  display: flex;
  align-items: stretch;
  gap: 0;
  overflow-x: auto;
  padding-bottom: 4px;
}

.funnel-node {
  flex: 1 1 0;
  min-width: 148px;
  padding: 12px 14px;
  border-radius: 14px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: linear-gradient(160deg, color-mix(in srgb, var(--accent) 14%, transparent), rgba(255, 255, 255, 0.02) 65%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.05);
  position: relative;
}

.funnel-node::before {
  content: '';
  position: absolute;
  left: 0;
  top: 12px;
  bottom: 12px;
  width: 3px;
  border-radius: 3px;
  background: var(--accent);
  box-shadow: 0 0 12px var(--accent);
}

.node-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.node-icon {
  width: 24px;
  height: 24px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  color: var(--accent);
  background: color-mix(in srgb, var(--accent) 16%, transparent);
  border: 1px solid color-mix(in srgb, var(--accent) 30%, transparent);
}

.node-value {
  font-size: 24px;
  font-weight: 700;
  color: #f5f5f7;
  font-variant-numeric: tabular-nums;
  line-height: 1.1;
}

.node-label {
  margin-top: 8px;
  font-size: 12.5px;
  font-weight: 600;
  color: #e2e2f0;
}

.node-sub {
  margin-top: 2px;
  font-size: 10.5px;
  color: #7c7c96;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.funnel-arrow {
  flex-shrink: 0;
  width: 42px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  position: relative;
  color: #8e8ea8;
}

.arrow-line {
  width: 100%;
  height: 1px;
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.18), rgba(255, 255, 255, 0.04));
}

.arrow-line::after {
  content: '';
  display: block;
  float: right;
  width: 5px;
  height: 5px;
  border-top: 1px solid rgba(255, 255, 255, 0.35);
  border-right: 1px solid rgba(255, 255, 255, 0.35);
  transform: translateY(-3px) rotate(45deg);
}

.arrow-drop {
  font-size: 9.5px;
  color: #6b6b85;
  font-variant-numeric: tabular-nums;
}

.breakdown-row {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  margin-top: 12px;
}

.breakdown-chip {
  font-size: 11px;
  padding: 3px 9px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
}

.breakdown-chip b {
  color: #f5f5f7;
  margin-left: 3px;
}

.breakdown-chip.ok b {
  color: #86efac;
}
.breakdown-chip.violet b {
  color: #c4b5fd;
}
.breakdown-chip.warn b {
  color: #fcd34d;
}
.breakdown-chip.danger b {
  color: #fda4af;
}
.breakdown-chip.muted b {
  color: #c9c9dd;
}

/* ---------- Filters ---------- */
.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.pill-group {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.filter-pill {
  padding: 5px 12px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.filter-pill:hover {
  color: #f5f5f7;
  border-color: rgba(255, 255, 255, 0.18);
}

.filter-pill.active {
  color: #fff;
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.28), rgba(110, 198, 232, 0.2));
  border-color: rgba(255, 77, 109, 0.45);
  box-shadow: 0 6px 18px -10px rgba(255, 77, 109, 0.8);
}

.filter-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.seg-toggle {
  display: inline-flex;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  overflow: hidden;
  background: rgba(255, 255, 255, 0.03);
}

.seg-toggle button {
  padding: 5px 10px;
  border: 0;
  background: transparent;
  color: #8e8ea8;
  font-size: 11.5px;
  cursor: pointer;
}

.seg-toggle button.active {
  background: rgba(110, 198, 232, 0.16);
  color: #9bd8ef;
}

.group-select {
  width: 190px;
}

.group-select :deep(.el-select__wrapper) {
  background: rgba(15, 15, 25, 0.65);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.09) inset;
  min-height: 30px;
}

.search-wrap {
  position: relative;
}

.search-icon {
  position: absolute;
  left: 10px;
  top: 50%;
  transform: translateY(-50%);
  color: #6b6b85;
  font-size: 13px;
}

.search-input {
  width: 190px;
  height: 30px;
  padding: 0 10px 0 30px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(10, 10, 22, 0.55);
  color: #f5f5f7;
  font-size: 12px;
  outline: none;
}

.search-input:focus {
  border-color: rgba(110, 198, 232, 0.45);
}

.search-input::placeholder {
  color: #5e5e78;
}

.clear-btn {
  height: 30px;
  padding: 0 10px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: transparent;
  color: #9a9ab0;
  font-size: 11.5px;
  cursor: pointer;
}

.clear-btn:hover {
  color: #f5f5f7;
}

/* ---------- Workbench ---------- */
.workbench {
  display: grid;
  grid-template-columns: minmax(0, 1.02fr) minmax(380px, 0.98fr);
  gap: 16px;
  align-items: start;
}

.list-panel,
.detail-panel {
  padding: 16px 16px 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 420px;
}

.detail-panel {
  padding: 18px 20px;
  position: sticky;
  top: 0;
  max-height: calc(100vh - 128px);
  overflow-y: auto;
}

.detail-panel::-webkit-scrollbar {
  width: 5px;
}

.detail-panel::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.12);
  border-radius: 5px;
}

.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 0 4px;
}

.follow-btn {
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

.follow-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #6b6b85;
}

.follow-btn.active {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.3);
  background: rgba(74, 222, 128, 0.08);
}

.follow-btn.active .follow-dot {
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.8);
  animation: pulse 2s ease-in-out infinite;
}

.state {
  color: #9a9ab0;
  font-size: 13px;
  text-align: center;
  padding: 40px 12px;
}

.state.empty-rich,
.detail-empty {
  margin: auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 48px 16px;
}

.state-icon {
  font-size: 38px;
  color: #4a4a63;
  margin-bottom: 4px;
}

.state-title {
  font-size: 14px;
  font-weight: 600;
  color: #d4d4e3;
}

.state-sub {
  font-size: 12px;
  color: #7c7c96;
  line-height: 1.7;
  max-width: 320px;
  text-align: center;
}

.link-btn {
  margin-left: 6px;
  border: 0;
  background: transparent;
  color: #6ec6e8;
  font-size: 12px;
  cursor: pointer;
}

.trace-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 72vh;
  overflow-y: auto;
  padding-right: 4px;
}

.trace-list::-webkit-scrollbar {
  width: 5px;
}

.trace-list::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.12);
  border-radius: 5px;
}

.trace-card {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 11px 13px;
  border-radius: 13px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.025);
  text-align: left;
  cursor: pointer;
  color: inherit;
  transition: border-color 0.18s ease, background-color 0.18s ease, transform 0.18s ease;
}

.trace-card:hover {
  background: rgba(255, 255, 255, 0.045);
  border-color: rgba(255, 255, 255, 0.14);
}

.trace-card.selected {
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.11), rgba(110, 198, 232, 0.07));
  border-color: rgba(255, 77, 109, 0.4);
  box-shadow: 0 10px 26px -20px rgba(255, 77, 109, 0.9);
}

.trace-card-top {
  display: flex;
  align-items: center;
  gap: 6px;
}

.outcome-badge {
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 6px;
  border: 1px solid transparent;
  line-height: 17px;
}

.outcome-badge.ok {
  color: #86efac;
  background: rgba(74, 222, 128, 0.12);
  border-color: rgba(74, 222, 128, 0.25);
}
.outcome-badge.cyan {
  color: #7dd3fc;
  background: rgba(110, 198, 232, 0.12);
  border-color: rgba(110, 198, 232, 0.26);
}
.outcome-badge.violet {
  color: #c4b5fd;
  background: rgba(167, 139, 250, 0.12);
  border-color: rgba(167, 139, 250, 0.26);
}
.outcome-badge.warn {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.12);
  border-color: rgba(251, 191, 36, 0.26);
}
.outcome-badge.danger {
  color: #fda4af;
  background: rgba(244, 63, 94, 0.13);
  border-color: rgba(244, 63, 94, 0.28);
}
.outcome-badge.muted {
  color: #b6b6cc;
  background: rgba(255, 255, 255, 0.05);
  border-color: rgba(255, 255, 255, 0.09);
}

.source-tag {
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 5px;
  line-height: 16px;
}

.source-tag.proactive {
  color: #c4b5fd;
  background: rgba(167, 139, 250, 0.12);
  border: 1px solid rgba(167, 139, 250, 0.24);
}

.source-tag.dry {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.1);
  border: 1px solid rgba(251, 191, 36, 0.22);
}

.trace-time {
  margin-left: auto;
  font-size: 10.5px;
  color: #6b6b85;
  font-variant-numeric: tabular-nums;
}

.trace-sender {
  font-size: 11.5px;
  color: #9a9ab0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sender-name {
  color: #d4d4e3;
  font-weight: 600;
}

.trace-message {
  font-size: 13px;
  color: #f1f1f7;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.trace-card-bottom {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 2px;
}

.trigger-tag {
  font-size: 10.5px;
  color: #9bd8ef;
  background: rgba(110, 198, 232, 0.08);
  border: 1px solid rgba(110, 198, 232, 0.18);
  border-radius: 5px;
  padding: 1px 6px;
  white-space: nowrap;
}

.mini-pipe {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.mini-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #3a3a52;
  display: inline-block;
  transition: transform 0.18s ease;
}

.mini-dot.ok {
  background: #4ade80;
}
.mini-dot.danger {
  background: #fb7185;
}
.mini-dot.violet {
  background: #a78bfa;
}
.mini-dot.warn {
  background: #fbbf24;
}
.mini-dot.muted {
  background: #3a3a52;
}
.mini-dot.halt {
  box-shadow: 0 0 0 2px rgba(255, 255, 255, 0.16);
  transform: scale(1.15);
}

.trace-latency {
  margin-left: auto;
  font-size: 10.5px;
  color: #7c7c96;
  font-variant-numeric: tabular-nums;
}

/* ---------- Detail ---------- */
.detail-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.detail-outcome {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding-left: 12px;
  border-left: 3px solid #6b6b85;
}

.detail-outcome.ok {
  border-color: #4ade80;
}
.detail-outcome.cyan {
  border-color: #6ec6e8;
}
.detail-outcome.violet {
  border-color: #a78bfa;
}
.detail-outcome.warn {
  border-color: #fbbf24;
}
.detail-outcome.danger {
  border-color: #fb7185;
}

.detail-outcome-label {
  font-size: 19px;
  font-weight: 700;
  color: #f5f5f7;
  line-height: 1.25;
}

.detail-outcome-sub {
  font-size: 11.5px;
  color: #8e8ea8;
}

.detail-id {
  display: flex;
  align-items: center;
  gap: 6px;
}

.detail-id .mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  color: #6b6b85;
}

.detail-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.detail-section-title {
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.8px;
  color: #7c7c96;
  text-transform: uppercase;
}

.quote-bubble {
  padding: 11px 14px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.quote-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11px;
}

.quote-sender {
  color: #d4d4e3;
  font-weight: 600;
}

.quote-trigger {
  color: #9bd8ef;
  background: rgba(110, 198, 232, 0.08);
  border-radius: 5px;
  padding: 0 6px;
}

.quote-text {
  font-size: 13.5px;
  line-height: 1.65;
  color: #f1f1f7;
  word-break: break-word;
  white-space: pre-wrap;
}

/* pipeline steps */
.step-list {
  display: flex;
  flex-direction: column;
}

.step {
  display: flex;
  gap: 12px;
}

.step-rail {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: 24px;
  flex-shrink: 0;
}

.step-glyph {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.12);
  color: #9a9ab0;
  flex-shrink: 0;
}

.step.ok .step-glyph {
  color: #86efac;
  background: rgba(74, 222, 128, 0.12);
  border-color: rgba(74, 222, 128, 0.35);
}
.step.danger .step-glyph {
  color: #fda4af;
  background: rgba(244, 63, 94, 0.14);
  border-color: rgba(244, 63, 94, 0.4);
}
.step.violet .step-glyph {
  color: #c4b5fd;
  background: rgba(167, 139, 250, 0.14);
  border-color: rgba(167, 139, 250, 0.36);
}
.step.warn .step-glyph {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.12);
  border-color: rgba(251, 191, 36, 0.36);
}

.step-line {
  flex: 1;
  width: 1px;
  margin: 4px 0;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.16), rgba(255, 255, 255, 0.04));
  min-height: 18px;
}

.step-body {
  flex: 1;
  min-width: 0;
  padding: 2px 0 16px;
}

.step:last-child .step-body {
  padding-bottom: 2px;
}

.step-head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.step-title {
  font-size: 13px;
  font-weight: 600;
  color: #f1f1f7;
}

.step-status {
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 5px;
  background: rgba(255, 255, 255, 0.06);
  color: #9a9ab0;
}

.step.ok .step-status {
  color: #86efac;
}
.step.danger .step-status {
  color: #fda4af;
}
.step.violet .step-status {
  color: #c4b5fd;
}
.step.warn .step-status {
  color: #fcd34d;
}

.step.halted .step-body {
  background: linear-gradient(90deg, rgba(255, 255, 255, 0.035), transparent);
  border-radius: 10px;
  margin-left: -8px;
  padding-left: 8px;
  padding-right: 8px;
  border-left: 2px solid rgba(255, 255, 255, 0.16);
}

.step.halted.ok .step-body {
  border-left-color: rgba(74, 222, 128, 0.6);
}
.step.halted.danger .step-body {
  border-left-color: rgba(244, 63, 94, 0.65);
}
.step.halted.violet .step-body {
  border-left-color: rgba(167, 139, 250, 0.6);
}
.step.halted.warn .step-body {
  border-left-color: rgba(251, 191, 36, 0.6);
}

.step-detail {
  margin-top: 4px;
  font-size: 12.5px;
  line-height: 1.65;
  color: #b6b6cc;
  word-break: break-word;
}

.step.muted .step-detail {
  color: #6b6b85;
}

.step-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 7px;
}

.meta-pill {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  padding: 2px 7px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.06);
  font-size: 10.5px;
}

.meta-k {
  color: #7c7c96;
}

.meta-v {
  color: #d4d4e3;
  font-variant-numeric: tabular-nums;
}

/* reply */
.reply-bubble {
  padding: 12px 15px;
  border-radius: 4px 14px 14px 14px;
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.18), rgba(110, 198, 232, 0.12) 70%, rgba(167, 139, 250, 0.1));
  border: 1px solid rgba(255, 77, 109, 0.32);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.reply-text {
  font-size: 13.5px;
  line-height: 1.65;
  color: #fff;
  white-space: pre-wrap;
  word-break: break-word;
}

.marker-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.marker-chip {
  font-size: 10.5px;
  color: #9bd8ef;
  background: rgba(110, 198, 232, 0.1);
  border: 1px solid rgba(110, 198, 232, 0.24);
  border-radius: 6px;
  padding: 2px 7px;
}

.error-box {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(244, 63, 94, 0.1);
  border: 1px solid rgba(244, 63, 94, 0.3);
  color: #fecaca;
  font-size: 12.5px;
  line-height: 1.6;
  word-break: break-word;
}

.raw-box {
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(10, 10, 20, 0.45);
  padding: 8px 12px;
}

.raw-box summary {
  cursor: pointer;
  font-size: 11.5px;
  color: #8e8ea8;
  user-select: none;
}

.raw-box pre {
  margin-top: 8px;
  font-size: 12px;
  line-height: 1.65;
  color: #c9c9dd;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.usage-row {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.usage-pill {
  font-size: 10.5px;
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 7px;
  padding: 3px 8px;
}

.usage-pill b {
  color: #e2e2f0;
  font-weight: 600;
}

.usage-pill em {
  font-style: normal;
  color: #7c7c96;
}

@media (max-width: 1080px) {
  .workbench {
    grid-template-columns: 1fr;
  }
  .detail-panel {
    position: static;
    max-height: none;
  }
  .trace-list {
    max-height: 420px;
  }
}
</style>
