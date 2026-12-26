import { get } from './request'

export interface GuardLimits {
  groupEnabled: boolean
  repliesPerMinute: number
  cooldownSeconds: number
  dailyQuota: number
  contextWindowMinutes: number
  chatterEnabled: boolean
  chatterDecisionIntervalSeconds: number
  chatterMinHumanMessages: number
  chatterMinIntervalSeconds: number
  chatterProbability: number
  proactiveEnabled: boolean
  proactiveCheckSeconds: number
  proactiveMinIntervalMinutes: number
  proactiveProbability: number
  proactiveQuietHours: string
  imagegenEnabled: boolean
  imagegenProvider: string
  imagegenDailyLimit: number
  musicEnabled: boolean
  musicDailyLimit: number
  singEnabled: boolean
  singDailyLimit: number
  voiceEnabled: boolean
  voiceProvider: string
  privateRateLimitPerMinute: number
  wakeWords: string[]
}

export interface GuardGroupCard {
  groupId: number
  groupName: string | null
  presetKey: string | null
  hasProfile: boolean
  dryRun: boolean
  voiceAll: boolean
  minuteUsed: number
  minuteTtlSeconds: number
  cooldownTtlSeconds: number
  dailyUsed: number
  dailyTtlSeconds: number
  imagegenUsed: number
  imagegenTtlSeconds: number
  musicUsed: number
  musicTtlSeconds: number
  singUsed: number
  singTtlSeconds: number
  chatterWindowTtlSeconds: number
  proactiveIntervalTtlSeconds: number
}

export interface GuardPrivateLimit {
  userIdMasked: string
  minuteUsed: number
  minuteTtlSeconds: number
}

export interface GuardOverview {
  generatedAt: number
  redisAvailable: boolean
  keyPrefix: string
  scannedKeys: number
  scanCostMs: number
  limits: GuardLimits
  groups: GuardGroupCard[]
  privates: GuardPrivateLimit[]
}

export function getGuardOverview(): Promise<GuardOverview> {
  return get('/bot/guards/overview', { timeout: 15_000 })
}
