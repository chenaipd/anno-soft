import { get, post } from './request'
import { useUserStore } from '@/stores/user'
import { IS_DEMO } from '@/demo/isDemo'

export interface GalleryImageItem {
  fileName: string
  sizeBytes: number
  createdAt: number
  prompt: string | null
  url: string
}

export interface ImageGalleryOverview {
  enabled: boolean
  ready: boolean
  provider: string
  storeDir: string
  dailyLimitPerGroup: number
  items: GalleryImageItem[]
}

export interface ImagePreviewResult {
  mode: 'bytes' | 'url' | string
  fileName: string | null
  dataUrl: string | null
  url: string | null
  prompt: string
  provider: string
  latencyMs: number
}

export function getImageGallery(): Promise<ImageGalleryOverview> {
  return get('/bot/images')
}

export function generateImagePreview(prompt: string): Promise<ImagePreviewResult> {
  return post('/bot/images/preview', { prompt }, { timeout: 120_000 })
}

/** 带登录头读取图片为 object URL（img 标签无法附加 Authorization，开启鉴权时也能看） */
export async function fetchBotImageObjectUrl(path: string): Promise<string> {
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
