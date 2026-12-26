<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { EChartsOption } from 'echarts'
import {
  Aim,
  ChatDotRound,
  Histogram,
  Refresh,
  Timer,
  TrendCharts,
  UserFilled,
} from '@element-plus/icons-vue'
import { getBotInsights } from '@/api/insights'
import type { BotInsightsOverview } from '@/api/insights'
import { useEChart } from '@/composables/useEChart'

const router = useRouter()

const WEEKDAYS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日']
const DAY_OPTIONS = [
  { label: '7 天', value: 7 },
  { label: '30 天', value: 30 },
  { label: '90 天', value: 90 },
  { label: '全部', value: 365 },
]
const CONTENT_LABELS: Record<string, string> = {
  text: '文本',
  image: '图片',
  record: '语音',
  video: '视频',
  face: '表情',
}
const CONTENT_COLORS: Record<string, string> = {
  text: '#6ec6e8',
  image: '#ff8fa3',
  record: '#a78bfa',
  video: '#fbbf24',
  face: '#4ade80',
}

const overview = ref<BotInsightsOverview | null>(null)
const loading = ref(true)
const failed = ref(false)
const groupId = ref<number>(0)
const days = ref<number>(90)

const heatEl = ref<HTMLElement | null>(null)
const trendEl = ref<HTMLElement | null>(null)
const senderEl = ref<HTMLElement | null>(null)
const contentEl = ref<HTMLElement | null>(null)

const AXL = { color: '#7c7c96', fontSize: 10 }
const SPLIT = { lineStyle: { color: 'rgba(255,255,255,0.06)' } }
const TOOLTIP = {
  backgroundColor: 'rgba(16,16,30,0.94)',
  borderColor: 'rgba(255,255,255,0.12)',
  textStyle: { color: '#f5f5f7', fontSize: 12 },
}

const heatmapOption = computed<EChartsOption | null>(() => {
  const data = overview.value?.heatmap ?? []
  if (!data.length) return null
  const max = Math.max(...data.map((d) => d.count), 1)
  return {
    backgroundColor: 'transparent',
    tooltip: {
      ...TOOLTIP,
      formatter: (params: any) => {
        const [hour, weekday, count] = params.value
        return `${WEEKDAYS[weekday]} ${String(hour).padStart(2, '0')}:00 - ${String(hour + 1).padStart(2, '0')}:00<br/>消息数：<b>${count}</b>`
      },
    },
    grid: { top: 12, left: 44, right: 62, bottom: 24 },
    xAxis: {
      type: 'category',
      data: Array.from({ length: 24 }, (_, h) => `${h}`),
      splitArea: { show: false },
      axisLine: { lineStyle: { color: 'rgba(255,255,255,0.1)' } },
      axisTick: { show: false },
      axisLabel: { ...AXL, interval: 1, formatter: (v: string) => `${v}:00` },
    },
    yAxis: {
      type: 'category',
      data: WEEKDAYS,
      axisLine: { lineStyle: { color: 'rgba(255,255,255,0.1)' } },
      axisTick: { show: false },
      axisLabel: { ...AXL, fontSize: 11 },
    },
    visualMap: {
      min: 0,
      max,
      calculable: false,
      orient: 'vertical',
      right: 2,
      top: 'center',
      itemWidth: 10,
      itemHeight: 110,
      textStyle: { color: '#8e8ea8', fontSize: 10 },
      inRange: { color: ['rgba(110,198,232,0.08)', '#1f4f6b', '#2f7fa6', '#6ec6e8', '#ff8fa3'] },
    },
    series: [
      {
        type: 'heatmap',
        data: data.map((d) => [d.hour, d.weekday, d.count]),
        itemStyle: { borderRadius: 3, borderColor: 'rgba(10,10,20,0.65)', borderWidth: 1 },
        emphasis: { itemStyle: { shadowBlur: 10, shadowColor: 'rgba(110,198,232,0.5)' } },
      },
    ],
  }
})

const trendOption = computed<EChartsOption | null>(() => {
  const rows = overview.value?.dailyTrend ?? []
  if (!rows.length) return null
  return {
    backgroundColor: 'transparent',
    tooltip: { ...TOOLTIP, trigger: 'axis' },
    legend: {
      top: 0,
      right: 0,
      itemWidth: 12,
      itemHeight: 8,
      textStyle: { color: '#9a9ab0', fontSize: 11 },
      data: ['入站', '出站'],
    },
    grid: { top: 34, left: 38, right: 12, bottom: 24 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: rows.map((r) => r.day.slice(5)),
      axisLine: { lineStyle: { color: 'rgba(255,255,255,0.1)' } },
      axisLabel: { ...AXL },
    },
    yAxis: { type: 'value', splitLine: SPLIT, axisLabel: { ...AXL } },
    series: [
      {
        name: '入站',
        type: 'line',
        smooth: true,
        symbolSize: 5,
        data: rows.map((r) => r.inbound),
        itemStyle: { color: '#6ec6e8' },
        lineStyle: { width: 2, color: '#6ec6e8' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(110,198,232,0.25)' },
              { offset: 1, color: 'rgba(110,198,232,0.01)' },
            ],
          },
        },
      },
      {
        name: '出站',
        type: 'line',
        smooth: true,
        symbolSize: 5,
        data: rows.map((r) => r.outbound),
        itemStyle: { color: '#ff8fa3' },
        lineStyle: { width: 2, color: '#ff8fa3' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(255,143,163,0.22)' },
              { offset: 1, color: 'rgba(255,143,163,0.01)' },
            ],
          },
        },
      },
    ],
  }
})

const senderOption = computed<EChartsOption | null>(() => {
  const rows = overview.value?.topSenders ?? []
  if (!rows.length) return null
  const sorted = [...rows].reverse()
  return {
    backgroundColor: 'transparent',
    tooltip: { ...TOOLTIP, trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { top: 8, left: 86, right: 34, bottom: 20 },
    xAxis: { type: 'value', splitLine: SPLIT, axisLabel: { ...AXL } },
    yAxis: {
      type: 'category',
      data: sorted.map((r) => (r.name.length > 8 ? `${r.name.slice(0, 8)}…` : r.name)),
      axisLine: { lineStyle: { color: 'rgba(255,255,255,0.1)' } },
      axisTick: { show: false },
      axisLabel: { ...AXL, fontSize: 11, color: '#c9c9dd' },
    },
    series: [
      {
        type: 'bar',
        barWidth: '56%',
        data: sorted.map((r) => r.count),
        itemStyle: {
          borderRadius: [0, 6, 6, 0],
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 1,
            y2: 0,
            colorStops: [
              { offset: 0, color: 'rgba(110,198,232,0.45)' },
              { offset: 1, color: '#ff8fa3' },
            ],
          },
        },
        label: { show: true, position: 'right', color: '#9a9ab0', fontSize: 10 },
      },
    ],
  }
})

const contentOption = computed<EChartsOption | null>(() => {
  const rows = overview.value?.contentTypes ?? []
  if (!rows.length) return null
  return {
    backgroundColor: 'transparent',
    tooltip: { ...TOOLTIP, trigger: 'item', formatter: '{b}：{c} 条（{d}%）' },
    legend: {
      bottom: 0,
      left: 'center',
      itemWidth: 10,
      itemHeight: 8,
      textStyle: { color: '#9a9ab0', fontSize: 11 },
    },
    series: [
      {
        type: 'pie',
        radius: ['48%', '72%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        itemStyle: { borderColor: 'rgba(10,10,20,0.8)', borderWidth: 2, borderRadius: 4 },
        label: { show: false },
        emphasis: { label: { show: false }, scaleSize: 4 },
        data: rows.map((r) => ({
          name: CONTENT_LABELS[r.type] ?? r.type,
          value: r.count,
          itemStyle: { color: CONTENT_COLORS[r.type] ?? '#6ec6e8' },
        })),
      },
    ],
  }
})

useEChart(heatEl, heatmapOption)
useEChart(trendEl, trendOption)
useEChart(senderEl, senderOption)
useEChart(contentEl, contentOption)

const avgPerDay = computed(() => {
  const s = overview.value?.summary
  if (!s || s.activeDays <= 0) return 0
  return Math.round(s.total / s.activeDays)
})

const decisionItems = computed(() => {
  const d = overview.value?.decisions
  if (!d) return []
  const max = Math.max(d.total, 1)
  return [
    { key: 'replied', label: '已回复', count: d.replied, tone: 'ok', width: (d.replied / max) * 100 },
    { key: 'dry', label: '演练', count: d.dryRun, tone: 'cyan', width: (d.dryRun / max) * 100 },
    { key: 'silent', label: '哨兵沉默', count: d.silent, tone: 'violet', width: (d.silent / max) * 100 },
    { key: 'blocked', label: '被拦截', count: d.blocked, tone: 'warn', width: (d.blocked / max) * 100 },
    { key: 'ignored', label: '未触发', count: d.ignored, tone: 'muted', width: (d.ignored / max) * 100 },
    { key: 'error', label: '异常', count: d.error, tone: 'danger', width: (d.error / max) * 100 },
  ]
})

function busyHourLabel(): string {
  const h = overview.value?.summary.busiestHour ?? 0
  return `${String(h).padStart(2, '0')}:00 - ${String((h + 1) % 24).padStart(2, '0')}:00`
}

function formatLatency(ms: number): string {
  if (!ms) return '—'
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${ms}ms`
}

function formatNumber(n: number): string {
  return (n ?? 0).toLocaleString('zh-CN')
}

async function load() {
  loading.value = true
  try {
    overview.value = await getBotInsights(groupId.value > 0 ? groupId.value : null, days.value)
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

function onGroupChange() {
  void load()
}

function onDaysChange(value: number) {
  days.value = value
  void load()
}

function resetGroupIfMissing() {
  if (!overview.value) return
  if (groupId.value > 0 && !overview.value.groups.some((g) => g.groupId === groupId.value)) {
    groupId.value = 0
  }
}

onMounted(async () => {
  await load()
  resetGroupIfMissing()
})
</script>

<template>
  <div class="insights-page">
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">GROUP INSIGHTS · 群聊数据显微镜</p>
        <h1 class="hero-title">群聊洞察</h1>
        <p class="hero-sub">
          按群与时间窗口看活跃度：时段热力图、消息趋势、活跃成员排行、内容构成，以及近期 AI 决策结果分布。
        </p>
      </div>
      <div class="hero-controls">
        <el-select v-model="groupId" class="group-select" @change="onGroupChange">
          <el-option :value="0" label="全部群聊" />
          <el-option
            v-for="g in overview?.groups ?? []"
            :key="g.groupId"
            :value="g.groupId"
            :label="`${g.groupName || `群 ${g.groupId}`} · ${g.messageCount} 条`"
          />
        </el-select>
        <div class="days-toggle">
          <button
            v-for="opt in DAY_OPTIONS"
            :key="opt.value"
            type="button"
            :class="{ active: days === opt.value }"
            @click="onDaysChange(opt.value)"
          >
            {{ opt.label }}
          </button>
        </div>
        <el-button size="small" :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
      </div>
    </section>

    <div v-if="loading && !overview" class="glass-card state">正在汇总群聊数据…</div>
    <div v-else-if="!overview" class="glass-card state">
      {{ failed ? '读取群聊洞察失败，请确认后端运行中' : '暂无数据' }}
    </div>

    <template v-else>
      <!-- 统计卡 -->
      <section class="stats-grid">
        <div class="stat-card glass-card">
          <div class="stat-head">
            <span class="stat-icon"><el-icon><ChatDotRound /></el-icon></span>
            <span class="stat-label">消息总量</span>
          </div>
          <div class="stat-value">{{ formatNumber(overview.summary.total) }}</div>
          <div class="stat-sub">入站 {{ formatNumber(overview.summary.inbound) }} · 出站 {{ formatNumber(overview.summary.outbound) }}</div>
        </div>
        <div class="stat-card glass-card">
          <div class="stat-head">
            <span class="stat-icon cyan"><el-icon><Histogram /></el-icon></span>
            <span class="stat-label">活跃天数</span>
          </div>
          <div class="stat-value">{{ overview.summary.activeDays }}<small>天</small></div>
          <div class="stat-sub">日均 {{ avgPerDay }} 条消息</div>
        </div>
        <div class="stat-card glass-card">
          <div class="stat-head">
            <span class="stat-icon amber"><el-icon><Timer /></el-icon></span>
            <span class="stat-label">最活跃时段</span>
          </div>
          <div class="stat-value">{{ busyHourLabel() }}</div>
          <div class="stat-sub">该时段 {{ overview.summary.busiestHourCount }} 条消息</div>
        </div>
        <div class="stat-card glass-card">
          <div class="stat-head">
            <span class="stat-icon pink"><el-icon><UserFilled /></el-icon></span>
            <span class="stat-label">活跃之星</span>
          </div>
          <div class="stat-value name-value">{{ overview.summary.topSender || '—' }}</div>
          <div class="stat-sub">发言 {{ overview.summary.topSenderCount }} 条</div>
        </div>
        <div class="stat-card glass-card clickable" @click="router.push('/dashboard/decisions')">
          <div class="stat-head">
            <span class="stat-icon violet"><el-icon><Aim /></el-icon></span>
            <span class="stat-label">近期决策</span>
            <span class="stat-link">查看详情 →</span>
          </div>
          <div class="stat-value">{{ formatNumber(overview.decisions.total) }}</div>
          <div class="stat-sub">
            平均延迟 {{ formatLatency(overview.decisions.avgLatencyMs) }} · {{ formatNumber(overview.decisions.totalTokens) }} tokens
          </div>
        </div>
      </section>

      <div v-loading="loading" element-loading-background="rgba(16,16,30,0.35)" class="charts-wrap">
        <!-- 热力图 -->
        <section class="glass-card chart-card wide">
          <div class="card-head">
            <div class="section-title">
              <el-icon><Histogram /></el-icon>
              <span>活跃时段热力图</span>
              <span class="section-sub">周几 × 24 小时</span>
            </div>
            <span class="card-note">颜色越亮消息越多</span>
          </div>
          <div v-if="overview.heatmap.length" ref="heatEl" class="chart-box heat"></div>
          <div v-else class="chart-empty">时间窗口内暂无消息数据</div>
        </section>

        <div class="two-col">
          <section class="glass-card chart-card">
            <div class="card-head">
              <div class="section-title">
                <el-icon><TrendCharts /></el-icon>
                <span>消息趋势</span>
                <span class="section-sub">每日入站 / 出站</span>
              </div>
            </div>
            <div v-if="overview.dailyTrend.length" ref="trendEl" class="chart-box"></div>
            <div v-else class="chart-empty">时间窗口内暂无趋势数据</div>
          </section>

          <section class="glass-card chart-card">
            <div class="card-head">
              <div class="section-title">
                <el-icon><UserFilled /></el-icon>
                <span>活跃成员 Top 10</span>
                <span class="section-sub">按入站发言数</span>
              </div>
            </div>
            <div v-if="overview.topSenders.length" ref="senderEl" class="chart-box"></div>
            <div v-else class="chart-empty">时间窗口内暂无成员发言</div>
          </section>
        </div>

        <div class="two-col">
          <section class="glass-card chart-card">
            <div class="card-head">
              <div class="section-title">
                <el-icon><ChatDotRound /></el-icon>
                <span>消息内容构成</span>
                <span class="section-sub">入站消息类型占比</span>
              </div>
            </div>
            <div v-if="overview.contentTypes.length" ref="contentEl" class="chart-box small"></div>
            <div v-else class="chart-empty">时间窗口内暂无内容数据</div>
          </section>

          <section class="glass-card decision-card">
            <div class="card-head">
              <div class="section-title">
                <el-icon><Aim /></el-icon>
                <span>近期决策结果</span>
                <span class="section-sub">最近最多 300 条</span>
              </div>
              <button type="button" class="link-btn" @click="router.push('/dashboard/decisions')">决策追踪 →</button>
            </div>
            <div v-if="overview.decisions.total === 0" class="chart-empty">
              暂无决策记录——让 bot 在群里接几句话或去 Bot 沙箱模拟一条
            </div>
            <div v-else class="decision-bars">
              <div v-for="item in decisionItems" :key="item.key" class="decision-row">
                <span class="d-label">{{ item.label }}</span>
                <div class="d-bar">
                  <i :class="item.tone" :style="{ width: `${Math.max(item.width, item.count > 0 ? 3 : 0)}%` }"></i>
                </div>
                <span class="d-count">{{ item.count }}</span>
              </div>
              <div class="decision-foot">
                <span class="foot-pill">平均延迟 <b>{{ formatLatency(overview.decisions.avgLatencyMs) }}</b></span>
                <span class="foot-pill">累计 tokens <b>{{ formatNumber(overview.decisions.totalTokens) }}</b></span>
                <span class="foot-pill">记录保留 <b>Redis 7 天</b></span>
              </div>
            </div>
          </section>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.insights-page {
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
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 20px 24px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background:
    radial-gradient(circle at 10% 20%, rgba(110, 198, 232, 0.15), transparent 46%),
    radial-gradient(circle at 90% 72%, rgba(167, 139, 250, 0.13), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero-glow {
  position: absolute;
  inset: -40% auto auto 34%;
  width: 320px;
  height: 320px;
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
  max-width: 620px;
}

.hero-controls {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  position: relative;
}

.group-select {
  width: 220px;
}

.group-select :deep(.el-select__wrapper) {
  background: rgba(15, 15, 25, 0.65);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.09) inset;
  min-height: 30px;
  border-radius: 9px;
}

.days-toggle {
  display: inline-flex;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  overflow: hidden;
  background: rgba(255, 255, 255, 0.03);
}

.days-toggle button {
  padding: 6px 10px;
  border: 0;
  background: transparent;
  color: #8e8ea8;
  font-size: 11.5px;
  cursor: pointer;
}

.days-toggle button.active {
  background: rgba(110, 198, 232, 0.16);
  color: #9bd8ef;
}

/* ---------- Stats ---------- */
.stats-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
}

.stat-card {
  padding: 14px 15px;
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}

.stat-card.clickable {
  cursor: pointer;
  transition: border-color 0.2s ease, transform 0.2s ease;
}

.stat-card.clickable:hover {
  border-color: rgba(167, 139, 250, 0.35);
  transform: translateY(-1px);
}

.stat-head {
  display: flex;
  align-items: center;
  gap: 6px;
}

.stat-icon {
  width: 24px;
  height: 24px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  color: #6ec6e8;
  background: rgba(110, 198, 232, 0.1);
  border: 1px solid rgba(110, 198, 232, 0.2);
}

.stat-icon.cyan {
  color: #38bdf8;
  background: rgba(56, 189, 248, 0.1);
  border-color: rgba(56, 189, 248, 0.2);
}
.stat-icon.amber {
  color: #fbbf24;
  background: rgba(251, 191, 36, 0.1);
  border-color: rgba(251, 191, 36, 0.2);
}
.stat-icon.pink {
  color: #ff8fa3;
  background: rgba(255, 143, 163, 0.1);
  border-color: rgba(255, 143, 163, 0.22);
}
.stat-icon.violet {
  color: #a78bfa;
  background: rgba(167, 139, 250, 0.1);
  border-color: rgba(167, 139, 250, 0.22);
}

.stat-label {
  font-size: 11px;
  color: #8e8ea8;
}

.stat-link {
  margin-left: auto;
  font-size: 10px;
  color: #c4b5fd;
}

.stat-value {
  font-size: 22px;
  font-weight: 700;
  color: #f5f5f7;
  line-height: 1.2;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.stat-value small {
  font-size: 11px;
  font-weight: 400;
  color: #8e8ea8;
  margin-left: 3px;
}

.stat-value.name-value {
  font-size: 16px;
  line-height: 1.5;
}

.stat-sub {
  font-size: 10.5px;
  color: #7c7c96;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ---------- Charts ---------- */
.charts-wrap {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.chart-card,
.decision-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}

.two-col {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
  align-items: stretch;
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

.section-sub {
  font-size: 11px;
  font-weight: 400;
  color: #7c7c96;
}

.card-note {
  font-size: 10.5px;
  color: #6b6b85;
}

.chart-box {
  width: 100%;
  height: 270px;
}

.chart-box.heat {
  height: 330px;
}

.chart-box.small {
  height: 240px;
}

.chart-empty {
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #6b6b85;
  font-size: 12px;
  text-align: center;
  padding: 0 16px;
}

/* ---------- Decisions ---------- */
.link-btn {
  border: 0;
  background: transparent;
  color: #c4b5fd;
  font-size: 11.5px;
  cursor: pointer;
  padding: 2px 4px;
}

.link-btn:hover {
  color: #ddd6fe;
}

.decision-bars {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding-top: 2px;
}

.decision-row {
  display: flex;
  align-items: center;
  gap: 9px;
}

.d-label {
  width: 64px;
  font-size: 11.5px;
  color: #b6b6cc;
  flex-shrink: 0;
}

.d-bar {
  flex: 1;
  height: 7px;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.06);
  overflow: hidden;
}

.d-bar i {
  display: block;
  height: 100%;
  border-radius: 7px;
  background: #6ec6e8;
  transition: width 0.5s ease;
}

.d-bar i.ok {
  background: #4ade80;
}
.d-bar i.cyan {
  background: #6ec6e8;
}
.d-bar i.violet {
  background: #a78bfa;
}
.d-bar i.warn {
  background: #fbbf24;
}
.d-bar i.muted {
  background: #4a4a63;
}
.d-bar i.danger {
  background: #fb7185;
}

.d-count {
  width: 34px;
  text-align: right;
  font-size: 11.5px;
  font-weight: 600;
  color: #e2e2f0;
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.decision-foot {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
  padding-top: 10px;
  border-top: 1px dashed rgba(255, 255, 255, 0.08);
}

.foot-pill {
  font-size: 10.5px;
  color: #9a9ab0;
  padding: 3px 8px;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.06);
}

.foot-pill b {
  color: #e2e2f0;
  font-weight: 600;
}

@media (max-width: 1180px) {
  .stats-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 960px) {
  .two-col {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 680px) {
  .stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
