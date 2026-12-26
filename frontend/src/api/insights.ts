import { get } from './request'

export interface InsightsSummary {
  total: number
  inbound: number
  outbound: number
  activeDays: number
  busiestHour: number
  busiestHourCount: number
  topSender: string | null
  topSenderCount: number
  firstTime: string
  lastTime: string
}

export interface InsightsDailyPoint {
  day: string
  inbound: number
  outbound: number
}

export interface InsightsHeatmapCell {
  weekday: number
  hour: number
  count: number
}

export interface InsightsRankItem {
  name: string
  count: number
}

export interface InsightsContentSlice {
  type: string
  count: number
}

export interface InsightsDecisionStats {
  total: number
  replied: number
  dryRun: number
  silent: number
  blocked: number
  ignored: number
  error: number
  avgLatencyMs: number
  totalTokens: number
}

export interface InsightsGroupOption {
  groupId: number
  groupName: string | null
  messageCount: number
}

export interface BotInsightsOverview {
  generatedAt: number
  groupId: number | null
  days: number
  summary: InsightsSummary
  dailyTrend: InsightsDailyPoint[]
  heatmap: InsightsHeatmapCell[]
  topSenders: InsightsRankItem[]
  contentTypes: InsightsContentSlice[]
  decisions: InsightsDecisionStats
  groups: InsightsGroupOption[]
}

export function getBotInsights(groupId: number | null, days: number): Promise<BotInsightsOverview> {
  return get('/bot/insights/overview', {
    params: {
      ...(groupId ? { groupId } : {}),
      days,
    },
    timeout: 20_000,
  })
}
