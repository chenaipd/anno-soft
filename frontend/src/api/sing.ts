import { get, post } from './request'
import { useUserStore } from '@/stores/user'
import { IS_DEMO } from '@/demo/isDemo'

export interface SingOptions {
  enabled: boolean
  configured: boolean
  online: boolean
  busy: boolean
  freeVramMb: number | null
  gpu: string | null
  voices: string[]
  voiceId: string
  clipDurationSeconds: number
  diffusionSteps: number
  dailyLimitPerGroup: number
}

export interface SingSongItem {
  id: number
  title: string
  artist: string
  durationMs: number
}

export interface SingSearchResult {
  query: string
  songs: SingSongItem[]
}

export interface SingGenerateRequest {
  songId: number
  title?: string
  artist?: string
  durationMs?: number
  voiceId?: string | null
  startSec?: number | null
  durationSec?: number | null
  diffusionSteps?: number | null
}

export interface SingCoverItem {
  fileName: string
  url: string
  title: string
  artist: string
  songId: number
  voiceId: string
  startSec: number
  durationSec: number
  diffusionSteps: number
  sizeBytes: number
  elapsedMs: number
  createdAt: number
}

export interface SingHistory {
  items: SingCoverItem[]
}

export function getSingOptions(): Promise<SingOptions> {
  return get('/bot/sing/options')
}

export function searchSingSongs(q: string): Promise<SingSearchResult> {
  return get('/bot/sing/search', { params: { q }, timeout: 15_000 })
}

export function generateSingCover(data: SingGenerateRequest): Promise<SingCoverItem> {
  return post('/bot/sing/generate', data, { timeout: 320_000 })
}

export function getSingHistory(): Promise<SingHistory> {
  return get('/bot/sing/history')
}

/** 带鉴权头读取翻唱音频为 object URL（audio 标签无法附加 Authorization） */
export async function fetchSingAudioObjectUrl(path: string): Promise<string> {
  if (IS_DEMO) {
    const { resolveDemoBlobUrl } = await import('@/demo/mockServer')
    return resolveDemoBlobUrl(path)
  }
  const base = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')
  const userStore = useUserStore()
  const headers: Record<string, string> = {}
  if (userStore.token) {
    headers.Authorization = `Bearer ${userStore.token}`
  }
  const url = path.startsWith('http') ? path : `${base}${path.replace(/^\/api/, '')}`
  const resp = await fetch(url, { headers })
  if (!resp.ok) {
    throw new Error(`HTTP ${resp.status}`)
  }
  return URL.createObjectURL(await resp.blob())
}
