import { get } from './request'

export interface BotMetricsSummary {
  totalMessages: number
  inboundOk: number
  outboundOk: number
  outboundFailed: number
  limitedCount: number
  dryRunCount: number
  failureRate: number
  visionDescribedCount: number
  groupMessages: number
  privateMessages: number
  knowledgeDocCount: number
  knowledgeChunkCount: number
  presetCount: number
  ragStoreReady: boolean
  embeddingModel: string
}

export interface DailyTrendPoint {
  day: string
  inbound: number
  outboundOk: number
  outboundFailed: number
}

export interface HourlyPoint {
  hour: number
  count: number
}

export interface StatusSlice {
  status: string
  direction: string
  count: number
}

export interface SessionSlice {
  sessionType: string
  count: number
}

export interface BotMetrics {
  summary: BotMetricsSummary
  dailyTrend: DailyTrendPoint[]
  hourlyDistribution: HourlyPoint[]
  statusBreakdown: StatusSlice[]
  sessionBreakdown: SessionSlice[]
}

export interface PanelOutcome {
  panel: string
  ok: boolean
  detail: string
  costMillis: number
  threadName: string | null
}

export interface DashboardAggregateResult {
  mode: string
  elapsedMillis: number
  serverThread: string
  panels: PanelOutcome[]
  workerThreads: string[]
}

export function getBotMetrics(days: number): Promise<BotMetrics> {
  return get('/bot/metrics', { params: { days } })
}

export function runDashboardAggregate(
  mode: 'pool' | 'virtual',
  threads: number,
  tasks: number,
): Promise<DashboardAggregateResult> {
  return get('/dashboard/aggregate', {
    params: { mode, threads, tasks },
    timeout: 20_000,
  })
}
