import { get, post } from './request'

export interface VoiceEmotionOption {
  key: string
  label: string
}

export interface VoiceOptions {
  available: boolean
  provider: string
  character: string
  mediaType: string
  maxChars: number
  translateEnabled: boolean
  baseUrl: string
  emotions: VoiceEmotionOption[]
}

export interface VoicePreviewRequest {
  text: string
  emotion?: string | null
}

export interface VoicePreview {
  audioBase64: string
  mimeType: string
  byteSize: number
  provider: string
  character: string
  emotion: string | null
  lang: string
  latencyMs: number
  truncated: boolean
  cleanedNote: string | null
}

export function getVoiceOptions(): Promise<VoiceOptions> {
  return get('/bot/voice/preview/options')
}

export function previewVoice(data: VoicePreviewRequest): Promise<VoicePreview> {
  return post('/bot/voice/preview', data, { timeout: 120_000 })
}
