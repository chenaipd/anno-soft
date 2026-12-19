<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import type { EChartsOption } from 'echarts'
import { helloApi } from '@/api/demo'
import type { HelloResult } from '@/api/demo'
import { getBotMetrics, runDashboardAggregate } from '@/api/ops'
import type { BotMetrics, DashboardAggregateResult } from '@/api/ops'
import { useEChart } from '@/composables/useEChart'

const router = useRouter()

const rangeOptions = [
  { label: '7天', value: 7 },
  { label: '30天', value: 30 },
  { label: '全部', value: 365 },
] as const

const selectedDays = ref<number>(365)
const metrics = ref<BotMetrics | null>(null)
const metricsLoading = ref(true)
const metricsError = ref('')

const hello = ref<HelloResult | null>(null)
const helloLoading = ref(true)

const benchThreads = ref(3)
const benchTasks = ref(2)
const benchLoading = ref(false)
const poolResult = ref<DashboardAggregateResult | null>(null)
const virtualResult = ref<DashboardAggregateResult | null>(null)

const summary = computed(() => metrics.value?.summary ?? null)

const totalTasks = computed(() => benchTasks.value * 3)

const speedupText = computed(() => {
  if (!poolResult.value || !virtualResult.value || virtualResult.value.elapsedMillis <= 0) {
    return ''
  }
  const ratio = poolResult.value.elapsedMillis / virtualResult.value.elapsedMillis
  return `${ratio.toFixed(2)}x 加速`
})

const dailyTrendOption = computed<EChartsOption | null>(() => {
  const rows = metrics.value?.dailyTrend ?? []
  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      backgroundColor: 'rgba(16, 16, 30, 0.94)',
      borderColor: 'rgba(255, 255, 255, 0.12)',
      textStyle: { color: '#f5f5f7', fontSize: 12 },
    },
    legend: {
      top: 0,
      right: 0,
      itemWidth: 12,
      itemHeight: 8,
      textStyle: { color: '#9a9ab0', fontSize: 12 },
    },
    grid: { top: 38, right: 16, bottom: 28, left: 42 },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: rows.map((r) => r.day.slice(5)),
      axisLine: { lineStyle: { color: 'rgba(255,255,255,0.12)' } },
      axisLabel: { color: '#9a9ab0', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: 'rgba(255,255,255,0.06)' } },
      axisLabel: { color: '#6b6b85', fontSize: 11 },
    },
    series: [
      {
        name: '入站消息',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        data: rows.map((r) => r.inbound),
        itemStyle: { color: '#6ec6e8' },
        lineStyle: { width: 2.2, color: '#6ec6e8' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(110, 198, 232, 0.28)' },
              { offset: 1, color: 'rgba(110, 198, 232, 0.01)' },
            ],
          },
        },
      },
      {
        name: '成功回复',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        data: rows.map((r) => r.outboundOk),
        itemStyle: { color: '#4ade80' },
        lineStyle: { width: 2.2, color: '#4ade80' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(74, 222, 128, 0.22)' },
              { offset: 1, color: 'rgba(74, 222, 128, 0.01)' },
            ],
          },
        },
      },
      {
        name: '失败告警',
        type: 'line',
        smooth: true,
        symbolSize: 6,
        data: rows.map((r) => r.outboundFailed),
        itemStyle: { color: '#ff4d6d' },
        lineStyle: { width: 2, color: '#ff4d6d' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: 'rgba(255, 77, 109, 0.2)' },
              { offset: 1, color: 'rgba(255, 77, 109, 0.01)' },
            ],
          },
        },
      },
    ],
  }
})

const hourlyOption = computed<EChartsOption | null>(() => {
  const rows = metrics.value?.hourlyDistribution ?? []
  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: 'rgba(16, 16, 30, 0.94)',
      borderColor: 'rgba(255, 255, 255, 0.12)',
      textStyle: { color: '#f5f5f7', fontSize: 12 },
      formatter: (params: unknown) => {
        const list = Array.isArray(params) ? params : [params]
        const first = list[0] as { name?: string; value?: number } | undefined
        if (!first) return ''
        return `${first.name}:00 - ${first.name}:59<br/>消息量：<b>${first.value ?? 0}</b>`
      },
    },
    grid: { top: 34, right: 16, bottom: 28, left: 40 },
    xAxis: {
      type: 'category',
      data: rows.map((r) => String(r.hour).padStart(2, '0')),
      axisLine: { lineStyle: { color: 'rgba(255,255,255,0.12)' } },
      axisLabel: { color: '#9a9ab0', fontSize: 10, interval: 1 },
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: 'rgba(255,255,255,0.06)' } },
      axisLabel: { color: '#6b6b85', fontSize: 11 },
    },
    series: [
      {
        name: '消息数',
        type: 'bar',
        barMaxWidth: 18,
        data: rows.map((r) => ({
          value: r.count,
          itemStyle: {
            color: r.hour < 8 ? 'rgba(251, 191, 36, 0.55)' : '#6ec6e8',
            borderRadius: [4, 4, 0, 0],
          },
        })),
        markArea: {
          silent: true,
          itemStyle: { color: 'rgba(251, 191, 36, 0.07)' },
          label: {
            show: true,
            position: 'insideTop',
            color: '#fbbf24',
            fontSize: 10,
            distance: 6,
          },
          data: [[{ name: '00-08 静默降本', xAxis: '00' }, { xAxis: '07' }]],
        },
      },
    ],
  }
})

const breakdownOption = computed<EChartsOption | null>(() => {
  const sessionData = (metrics.value?.sessionBreakdown ?? []).map((item) => ({
    name: item.sessionType === 'group' ? '群聊' : item.sessionType === 'private' ? '私聊' : item.sessionType,
    value: item.count,
    itemStyle: {
      color: item.sessionType === 'group' ? '#6ec6e8' : '#a78bfa',
    },
  }))

  const statusLabel = (s: { direction: string; status: string }) => {
    const dir = s.direction === 'in' ? '入站' : s.direction === 'out' ? '出站' : s.direction
    return `${dir}/${s.status}`
  }
  const statusColor = (s: { direction: string; status: string }) => {
    if (s.status === 'failed') return '#ff4d6d'
    if (s.status === 'limited') return '#fbbf24'
    if (s.status === 'dry_run') return '#6b6b85'
    return s.direction === 'out' ? '#4ade80' : '#38bdf8'
  }
  const statusData = (metrics.value?.statusBreakdown ?? []).map((item) => ({
    name: statusLabel(item),
    value: item.count,
    itemStyle: { color: statusColor(item) },
  }))

  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'item',
      backgroundColor: 'rgba(16, 16, 30, 0.94)',
      borderColor: 'rgba(255, 255, 255, 0.12)',
      textStyle: { color: '#f5f5f7', fontSize: 12 },
      formatter: '{a}<br/>{b}: <b>{c}</b> ({d}%)',
    },
    title: [
      {
        text: '会话类型',
        left: '24%',
        bottom: 6,
        textAlign: 'center',
        textStyle: { color: '#9a9ab0', fontSize: 12, fontWeight: 500 },
      },
      {
        text: '方向与状态',
        left: '70%',
        bottom: 6,
        textAlign: 'center',
        textStyle: { color: '#9a9ab0', fontSize: 12, fontWeight: 500 },
      },
    ],
    series: [
      {
        name: '会话类型',
        type: 'pie',
        radius: ['32%', '50%'],
        center: ['24%', '43%'],
        avoidLabelOverlap: true,
        label: {
          color: '#d4d4e3',
          fontSize: 10.5,
          lineHeight: 14,
          overflow: 'none',
          formatter: '{b}\n{d}%',
        },
        labelLine: { length: 8, length2: 6, lineStyle: { color: 'rgba(255,255,255,0.22)' } },
        itemStyle: { borderColor: '#121222', borderWidth: 2 },
        data: sessionData,
      },
      {
        name: '方向与状态',
        type: 'pie',
        radius: ['32%', '50%'],
        center: ['70%', '43%'],
        avoidLabelOverlap: true,
        label: {
          color: '#d4d4e3',
          fontSize: 10.5,
          lineHeight: 14,
          overflow: 'none',
          formatter: '{b}\n{c}',
        },
        labelLine: { length: 8, length2: 6, lineStyle: { color: 'rgba(255,255,255,0.22)' } },
        itemStyle: { borderColor: '#121222', borderWidth: 2 },
        data: statusData,
      },
    ],
  }
})

const benchmarkOption = computed<EChartsOption | null>(() => {
  if (!poolResult.value || !virtualResult.value) return null
  return {
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      backgroundColor: 'rgba(16, 16, 30, 0.94)',
      borderColor: 'rgba(255, 255, 255, 0.12)',
      textStyle: { color: '#f5f5f7', fontSize: 12 },
      formatter: '{b}: <b>{c} ms</b>',
    },
    grid: { top: 14, right: 64, bottom: 20, left: 108 },
    xAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: 'rgba(255,255,255,0.06)' } },
      axisLabel: { color: '#6b6b85', fontSize: 11, formatter: '{value}ms' },
    },
    yAxis: {
      type: 'category',
      data: ['固定线程池', 'JDK 21 虚拟线程'],
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: '#f5f5f7', fontSize: 12 },
    },
    series: [
      {
        type: 'bar',
        barWidth: 22,
        data: [
          {
            value: poolResult.value.elapsedMillis,
            itemStyle: { color: '#fbbf24', borderRadius: [0, 6, 6, 0] },
          },
          {
            value: virtualResult.value.elapsedMillis,
            itemStyle: { color: '#4ade80', borderRadius: [0, 6, 6, 0] },
          },
        ],
        label: {
          show: true,
          position: 'right',
          color: '#f5f5f7',
          fontSize: 12,
          formatter: '{c} ms',
        },
      },
    ],
  }
})

const trendChartEl = ref<HTMLElement | null>(null)
const hourlyChartEl = ref<HTMLElement | null>(null)
const breakdownChartEl = ref<HTMLElement | null>(null)
const benchChartEl = ref<HTMLElement | null>(null)

useEChart(trendChartEl, dailyTrendOption)
useEChart(hourlyChartEl, hourlyOption)
useEChart(breakdownChartEl, breakdownOption)
useEChart(benchChartEl, benchmarkOption)

function fmtNum(n: number | undefined): string {
  return n == null ? '—' : n.toLocaleString('zh-CN')
}

function fmtTime(iso: string): string {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

async function loadMetrics(days: number) {
  metricsLoading.value = true
  metricsError.value = ''
  try {
    metrics.value = await getBotMetrics(days)
  } catch (e) {
    metricsError.value = e instanceof Error ? e.message : '指标加载失败'
  } finally {
    metricsLoading.value = false
  }
}

function switchRange(days: number) {
  if (selectedDays.value === days) return
  selectedDays.value = days
  loadMetrics(days)
}

async function runBenchmark() {
  benchLoading.value = true
  try {
    const [pool, virtual] = await Promise.all([
      runDashboardAggregate('pool', benchThreads.value, benchTasks.value),
      runDashboardAggregate('virtual', benchThreads.value, benchTasks.value),
    ])
    poolResult.value = pool
    virtualResult.value = virtual
  } finally {
    benchLoading.value = false
  }
}

onMounted(async () => {
  loadMetrics(selectedDays.value)
  try {
    hello.value = await helloApi()
  } finally {
    helloLoading.value = false
  }
})
</script>

<template>
  <div class="dashboard">
    <!-- 第 1 行：5 张 KPI 指标卡 -->
    <section class="kpi-grid">
      <div class="glass-card kpi-card">
        <div class="kpi-label">累计消息</div>
        <div class="kpi-value">{{ fmtNum(summary?.totalMessages) }}</div>
        <div class="kpi-foot">
          群 {{ fmtNum(summary?.groupMessages) }} · 私聊 {{ fmtNum(summary?.privateMessages) }}
        </div>
      </div>

      <div class="glass-card kpi-card accent-green">
        <div class="kpi-label">成功回复</div>
        <div class="kpi-value green">{{ fmtNum(summary?.outboundOk) }}</div>
        <div class="kpi-foot">入站有效 {{ fmtNum(summary?.inboundOk) }} 条</div>
      </div>

      <button
        type="button"
        class="glass-card kpi-card kpi-clickable accent-red"
        @click="router.push({ path: '/dashboard/logs', query: { direction: 'out', status: 'failed' } })"
      >
        <div class="kpi-label">
          失败告警
          <span class="kpi-arrow">查看明细 →</span>
        </div>
        <div class="kpi-value red">{{ fmtNum(summary?.outboundFailed) }}</div>
        <div class="kpi-foot">
          失败率 <b class="red">{{ summary ? summary.failureRate.toFixed(2) : '—' }}%</b>
          · 限流 {{ fmtNum(summary?.limitedCount) }}
        </div>
      </button>

      <button
        type="button"
        class="glass-card kpi-card kpi-clickable accent-cyan"
        @click="router.push({ path: '/dashboard/logs', query: { hasImageDesc: 'true' } })"
      >
        <div class="kpi-label">
          视觉转述
          <span class="kpi-arrow">筛选 →</span>
        </div>
        <div class="kpi-value cyan">{{ fmtNum(summary?.visionDescribedCount) }}</div>
        <div class="kpi-foot">多模态 image_desc 回填数</div>
      </button>

      <button
        type="button"
        class="glass-card kpi-card kpi-clickable"
        :class="summary?.ragStoreReady ? 'accent-green' : 'accent-amber'"
        @click="router.push('/dashboard/knowledge')"
      >
        <div class="kpi-label">
          知识库文档
          <span class="status-pill" :class="summary?.ragStoreReady ? 'ok' : 'warn'">
            <span class="dot" :class="summary?.ragStoreReady ? 'ok' : 'warn'"></span>
            {{ summary?.ragStoreReady ? '索引就绪' : '待重建' }}
          </span>
        </div>
        <div class="kpi-value">{{ fmtNum(summary?.knowledgeDocCount) }}</div>
        <div class="kpi-foot">
          {{ fmtNum(summary?.knowledgeChunkCount) }} 切片 · 人格 {{ fmtNum(summary?.presetCount) }} 个
        </div>
      </button>
    </section>

    <div v-if="metricsError" class="error-banner">{{ metricsError }}</div>

    <!-- 第 2 行：每日趋势 + 24h 分布 -->
    <section class="chart-row-2">
      <div class="glass-card chart-card">
        <div class="card-header">
          <div>
            <div class="card-title">每日消息吞吐趋势</div>
            <div class="card-sub">入站 / 成功回复 / 失败兜底三线对比</div>
          </div>
          <div class="range-tabs">
            <button
              v-for="opt in rangeOptions"
              :key="opt.value"
              type="button"
              class="range-btn"
              :class="{ active: selectedDays === opt.value }"
              @click="switchRange(opt.value)"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>
        <div v-if="metricsLoading && !metrics" class="chart-placeholder">加载指标中…</div>
        <div v-else ref="trendChartEl" class="chart-box"></div>
      </div>

      <div class="glass-card chart-card">
        <div class="card-header">
          <div>
            <div class="card-title">24h 活跃时段分布</div>
            <div class="card-sub">琥珀区标注 00:00-08:00 静默降本窗口</div>
          </div>
        </div>
        <div v-if="metricsLoading && !metrics" class="chart-placeholder">加载指标中…</div>
        <div v-else ref="hourlyChartEl" class="chart-box"></div>
      </div>
    </section>

    <!-- 第 3 行：会话/状态环形图 + JDK 21 虚拟线程对比压测 -->
    <section class="chart-row-3">
      <div class="glass-card chart-card">
        <div class="card-header">
          <div>
            <div class="card-title">会话类型与状态分布</div>
            <div class="card-sub">基于 MySQL 真实聚合（dry_run: {{ fmtNum(summary?.dryRunCount) }}）</div>
          </div>
        </div>
        <div v-if="metricsLoading && !metrics" class="chart-placeholder">加载指标中…</div>
        <div v-else ref="breakdownChartEl" class="chart-box-sm"></div>
      </div>

      <div class="glass-card chart-card bench-card">
        <div class="card-header bench-header">
          <div>
            <div class="card-title">
              JDK 21 虚拟线程 vs 固定线程池
              <span v-if="speedupText" class="speedup-badge">{{ speedupText }}</span>
            </div>
            <div class="card-sub">直连 /api/dashboard/aggregate · 并发调用 {{ totalTasks }} 个慢下游任务</div>
          </div>
          <div class="bench-controls">
            <label class="ctl">
              <span>线程数</span>
              <el-input-number v-model="benchThreads" :min="1" :max="8" size="small" class="num-input" />
            </label>
            <label class="ctl">
              <span>每类任务</span>
              <el-input-number v-model="benchTasks" :min="1" :max="5" size="small" class="num-input" />
            </label>
            <el-button type="primary" size="small" :loading="benchLoading" @click="runBenchmark">
              运行对比压测
            </el-button>
          </div>
        </div>

        <div v-if="!poolResult || !virtualResult" class="bench-empty">
          点击「运行对比压测」并行请求 <code>mode=pool</code> 与 <code>mode=virtual</code>，
          实时观察排队耗时与线程复用差异。
        </div>
        <template v-else>
          <div ref="benchChartEl" class="bench-chart"></div>
          <div class="threads-compare">
            <div class="thread-col">
              <div class="thread-head">
                <span class="dot warn"></span>
                固定池 ({{ poolResult.workerThreads.length }} 个复用线程)
                <span class="cost-tag">{{ poolResult.elapsedMillis }}ms</span>
              </div>
              <div class="pill-wrap">
                <span v-for="t in poolResult.workerThreads" :key="t" class="thread-pill warn">{{ t }}</span>
              </div>
            </div>
            <div class="thread-col">
              <div class="thread-head">
                <span class="dot ok"></span>
                虚拟线程 ({{ virtualResult.workerThreads.length }} 个独立线程)
                <span class="cost-tag ok">{{ virtualResult.elapsedMillis }}ms</span>
              </div>
              <div class="pill-wrap">
                <span v-for="t in virtualResult.workerThreads" :key="t" class="thread-pill ok">{{ t }}</span>
              </div>
            </div>
          </div>
          <div class="server-thread-note">
            Tomcat 载体请求线程：<code>{{ virtualResult.serverThread }}</code>
          </div>
        </template>
      </div>
    </section>

    <!-- 底部紧凑连通性状态栏 -->
    <footer class="glass-card status-bar">
      <span class="dot" :class="hello ? 'ok' : helloLoading ? '' : 'bad'"></span>
      <span class="status-label">后端连通性</span>
      <code class="endpoint">/api/demo/hello</code>
      <span v-if="helloLoading" class="status-muted">检测中…</span>
      <span v-else-if="hello" class="status-muted">
        {{ hello.message }} · userId {{ hello.userId ?? '—' }} · {{ fmtTime(hello.time) }}
      </span>
      <span v-else class="status-bad">请求失败，请检查后端服务</span>
      <span class="status-right">
        <span v-if="summary?.embeddingModel" class="model-tag">
          Embedding: {{ summary.embeddingModel }}
        </span>
      </span>
    </footer>
  </div>
</template>

<style scoped>
.dashboard {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1400px;
  margin: 0 auto;
  width: 100%;
}

.glass-card {
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  transition: border-color 0.25s ease, transform 0.2s ease;
}

.glass-card:hover {
  border-color: rgba(255, 255, 255, 0.16);
}

/* ---------- KPI Row ---------- */
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 14px;
}

@media (max-width: 1200px) {
  .kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.kpi-card {
  padding: 18px 20px;
  text-align: left;
  color: inherit;
  font-family: inherit;
  display: flex;
  flex-direction: column;
  gap: 8px;
  position: relative;
  overflow: hidden;
}

.kpi-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 2px;
  background: rgba(255, 255, 255, 0.1);
}

.kpi-card.accent-green::before {
  background: linear-gradient(90deg, #4ade80, rgba(74, 222, 128, 0.15));
}

.kpi-card.accent-red::before {
  background: linear-gradient(90deg, #ff4d6d, rgba(255, 77, 109, 0.15));
}

.kpi-card.accent-cyan::before {
  background: linear-gradient(90deg, #6ec6e8, rgba(110, 198, 232, 0.15));
}

.kpi-card.accent-amber::before {
  background: linear-gradient(90deg, #fbbf24, rgba(251, 191, 36, 0.15));
}

.kpi-clickable {
  cursor: pointer;
}

.kpi-clickable:hover {
  transform: translateY(-2px);
}

.kpi-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  font-size: 12.5px;
  color: #9a9ab0;
}

.kpi-arrow {
  font-size: 11px;
  color: #6b6b85;
}

.kpi-value {
  font-size: 28px;
  font-weight: 700;
  letter-spacing: -0.5px;
  color: #f5f5f7;
  line-height: 1.15;
}

.kpi-value.green {
  color: #4ade80;
}

.kpi-value.red,
.red {
  color: #ff4d6d;
}

.kpi-value.cyan {
  color: #6ec6e8;
}

.kpi-foot {
  font-size: 12px;
  color: #7c7c96;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 999px;
}

.status-pill.ok {
  color: #4ade80;
  background: rgba(74, 222, 128, 0.12);
}

.status-pill.warn {
  color: #fbbf24;
  background: rgba(251, 191, 36, 0.12);
}

/* ---------- Charts Rows ---------- */
.chart-row-2 {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 16px;
}

.chart-row-3 {
  display: grid;
  grid-template-columns: 1fr 1.25fr;
  gap: 16px;
}

@media (max-width: 1120px) {
  .chart-row-2,
  .chart-row-3 {
    grid-template-columns: 1fr;
  }
}

.chart-card {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
}

.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.card-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 600;
  color: #f5f5f7;
}

.card-sub {
  font-size: 12px;
  color: #7c7c96;
  margin-top: 3px;
}

.chart-box {
  width: 100%;
  height: 270px;
}

.chart-box-sm {
  width: 100%;
  height: 250px;
}

.chart-placeholder {
  height: 250px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #6b6b85;
  font-size: 13px;
}

/* ---------- Range Tabs ---------- */
.range-tabs {
  display: inline-flex;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 8px;
  padding: 2px;
  gap: 2px;
}

.range-btn {
  border: none;
  background: transparent;
  color: #9a9ab0;
  font-size: 12px;
  padding: 4px 10px;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.2s ease, color 0.2s ease;
}

.range-btn:hover {
  color: #f5f5f7;
}

.range-btn.active {
  background: rgba(110, 198, 232, 0.18);
  color: #6ec6e8;
  font-weight: 600;
}

/* ---------- Benchmark ---------- */
.bench-header {
  align-items: center;
}

.bench-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.ctl {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #9a9ab0;
}

.num-input {
  width: 82px;
}

.speedup-badge {
  font-size: 11px;
  font-weight: 700;
  color: #4ade80;
  background: rgba(74, 222, 128, 0.14);
  border: 1px solid rgba(74, 222, 128, 0.3);
  border-radius: 999px;
  padding: 2px 8px;
}

.bench-empty {
  padding: 48px 20px;
  text-align: center;
  color: #7c7c96;
  font-size: 13px;
  border: 1px dashed rgba(255, 255, 255, 0.1);
  border-radius: 12px;
  line-height: 1.8;
}

.bench-empty code {
  color: #6ec6e8;
  background: rgba(110, 198, 232, 0.1);
  padding: 1px 6px;
  border-radius: 4px;
}

.bench-chart {
  width: 100%;
  height: 112px;
}

.threads-compare {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

@media (max-width: 680px) {
  .threads-compare {
    grid-template-columns: 1fr;
  }
}

.thread-col {
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.06);
  border-radius: 10px;
  padding: 10px 12px;
}

.thread-head {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #d4d4e3;
  margin-bottom: 8px;
}

.cost-tag {
  margin-left: auto;
  font-size: 11px;
  color: #fbbf24;
  font-variant-numeric: tabular-nums;
}

.cost-tag.ok {
  color: #4ade80;
}

.pill-wrap {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.thread-pill {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  padding: 2px 7px;
  border-radius: 6px;
}

.thread-pill.warn {
  color: #fbbf24;
  background: rgba(251, 191, 36, 0.1);
  border: 1px solid rgba(251, 191, 36, 0.22);
}

.thread-pill.ok {
  color: #4ade80;
  background: rgba(74, 222, 128, 0.1);
  border: 1px solid rgba(74, 222, 128, 0.22);
}

.server-thread-note {
  font-size: 11.5px;
  color: #6b6b85;
}

.server-thread-note code {
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.05);
  padding: 1px 6px;
  border-radius: 4px;
}

/* ---------- Bottom Status Bar ---------- */
.status-bar {
  padding: 12px 18px;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 12.5px;
  flex-wrap: wrap;
}

.status-label {
  color: #d4d4e3;
  font-weight: 500;
}

.endpoint {
  font-size: 11.5px;
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 5px;
  padding: 1px 7px;
}

.status-muted {
  color: #9a9ab0;
}

.status-bad {
  color: #ff4d6d;
}

.status-right {
  margin-left: auto;
}

.model-tag {
  font-size: 11.5px;
  color: #6ec6e8;
  background: rgba(110, 198, 232, 0.1);
  border: 1px solid rgba(110, 198, 232, 0.2);
  border-radius: 6px;
  padding: 2px 8px;
}

.error-banner {
  padding: 10px 14px;
  border-radius: 10px;
  background: rgba(255, 77, 109, 0.12);
  border: 1px solid rgba(255, 77, 109, 0.3);
  color: #ff8fab;
  font-size: 13px;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #6b6b85;
  display: inline-block;
  flex-shrink: 0;
}

.dot.ok {
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.65);
}

.dot.warn {
  background: #fbbf24;
  box-shadow: 0 0 8px rgba(251, 191, 36, 0.65);
}

.dot.bad {
  background: #ff4d6d;
  box-shadow: 0 0 8px rgba(255, 77, 109, 0.65);
}
</style>
