import { del, get } from './request'

export interface RedisGuardLimits {
  repliesPerMinute: number
  cooldownSeconds: number
  dailyQuota: number
  imagegenDailyLimit: number
  musicDailyLimit: number
  privateRateLimitPerMinute: number
}

export interface GroupGuardItem {
  groupIdMasked: string
  minuteCount: number
  minuteTtlSeconds: number
  cooldownTtlSeconds: number
  dailyQuotaUsed: number
  dailyQuotaTtlSeconds: number
  imagegenUsed: number
  musicUsed: number
  chatterWindowTtlSeconds: number
  proactiveCooldownTtlSeconds: number
}

export interface PrivateRateItem {
  userIdMasked: string
  minuteCount: number
  minuteTtlSeconds: number
}

export interface RedisGuardsResult {
  redisAvailable: boolean
  onlineManageEnabled: boolean
  keyPrefix: string
  scannedKeys: number
  limits: RedisGuardLimits
  groups: GroupGuardItem[]
  privateLimits: PrivateRateItem[]
}

export interface OnlineSession {
  userId: number
  username: string
  jti: string
  loginTime: number
}

export function getRedisGuards(): Promise<RedisGuardsResult> {
  return get('/bot/redis-guards')
}

export function listOnlineSessions(): Promise<OnlineSession[]> {
  return get('/online')
}

export function kickOnlineUser(userId: number): Promise<void> {
  return del(`/online/${userId}`)
}

export function kickOnlineSession(userId: number, jti: string): Promise<void> {
  return del(`/online/${userId}/${jti}`)
}
