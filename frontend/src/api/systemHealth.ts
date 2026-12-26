import { get } from './request'

export interface HealthServiceStatus {
  key: string
  name: string
  status: 'up' | 'degraded' | 'down' | 'disabled' | string
  statusLabel: string
  latencyMs: number
  detail: string
  endpoint: string | null
  critical: boolean
}

export interface BotLoginStatus {
  enabled: boolean
  reachable: boolean
  loggedIn: boolean
  userId: number | null
  nickname: string | null
  accountQq: string | null
  apiBaseUrl: string | null
  webuiUrl: string | null
  latencyMs: number
  message: string
  qrAvailable: boolean
  qrImageDataUrl: string | null
  qrUrl: string | null
  qrExpiredMessage: string | null
  qrExpired: boolean
  qrStopped: boolean
  qrUpdatedAt: number
  logFile: string | null
}

export interface AutostartInfo {
  enabled: boolean
  botEnabled: boolean
  botCommand: string
  logName: string
  llbotLogFile: string
  gptsovitsEnabled: boolean
  botReadyTimeoutSeconds: number
}

export interface SystemHealthOverview {
  generatedAt: number
  uptimeSeconds: number
  overallStatus: 'up' | 'degraded' | 'down' | string
  overallLabel: string
  services: HealthServiceStatus[]
  botLogin: BotLoginStatus
  autostart: AutostartInfo
}

export function getSystemHealth(): Promise<SystemHealthOverview> {
  return get('/system/overview', { timeout: 20_000 })
}
