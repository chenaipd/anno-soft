import { get } from './request'
import { useUserStore } from '@/stores/user'
import { IS_DEMO } from '@/demo/isDemo'

export interface ReplyMarkers {
  voice: boolean
  emotion: string | null
  sticker: boolean
  drawPrompt: string | null
  musicQuery: string | null
  singQuery: string | null
}

export interface TraceUsage {
  promptTokens: number | null
  completionTokens: number | null
  totalTokens: number | null
  model: string | null
}

export interface TraceLayer {
  key: string
  title: string
  status: string
  detail: string
  meta: Record<string, unknown>
}

export interface DecisionTrace {
  id: string
  time: number
  messageLogId: number | null
  source: string
  groupId: number
  groupName: string | null
  senderId: number | null
  senderName: string
  message: string
  dryRun: boolean
  triggerSignal: string
  triggerLabel: string
  layers: TraceLayer[]
  outcome: string
  outcomeLabel: string
  haltStage: string | null
  reply: string | null
  rawReply: string | null
  markers: ReplyMarkers | null
  latencyMs: number | null
  usage: TraceUsage | null
  error: string | null
}

export interface LiveMedia {
  type: string
  url: string
}

export interface LiveMessage {
  id: number
  sessionType: string
  chatId: number
  senderId: number | null
  senderNickname: string | null
  direction: string
  status: string
  content: string | null
  imageDesc: string | null
  media: LiveMedia[]
  messageId: number
  messageTime: number
  createTime: number
}

export interface LiveGroup {
  groupId: number
  groupName: string | null
  presetKey: string | null
  lastTime: number
  messageCount: number
  lastPreview: string
  lastDirection: string
  lastStatus: string
}

export function listDecisions(
  params: { limit?: number; groupId?: number; outcome?: string; source?: string } = {},
): Promise<DecisionTrace[]> {
  return get('/bot/decisions', { params })
}

export function listLiveGroups(limit = 50): Promise<LiveGroup[]> {
  return get('/bot/live/groups', { params: { limit } })
}

export function listLiveMessages(chatId: number, limit = 80): Promise<LiveMessage[]> {
  return get('/bot/live/messages', { params: { chatId, limit } })
}

export interface BotLiveStreamHandlers {
  onMessage?: (msg: LiveMessage) => void
  onDecision?: (trace: DecisionTrace) => void
  onStatus?: (status: 'connected' | 'reconnecting' | 'closed') => void
}

/**
 * 订阅后端 SSE 实时流（fetch + ReadableStream：EventSource 无法带 Authorization 头）。
 * 断线自动重连（1s 起指数退避上限 8s），返回停止函数。
 */
export function openBotLiveStream(handlers: BotLiveStreamHandlers): () => void {
  if (IS_DEMO) {
    let stopInner: (() => void) | null = null
    let cancelled = false
    void import('@/demo/mockServer').then(({ openDemoLiveStream }) => {
      if (!cancelled) stopInner = openDemoLiveStream(handlers)
    })
    return () => {
      cancelled = true
      stopInner?.()
    }
  }
  const base = (import.meta.env.VITE_API_BASE_URL ?? '').replace(/\/$/, '')
  let stopped = false
  let controller: AbortController | null = null
  let retryTimer: number | null = null
  let retryDelay = 1000

  const parseFrame = (frame: string) => {
    let event = 'message'
    const dataLines: string[] = []
    for (const rawLine of frame.split('\n')) {
      const line = rawLine.endsWith('\r') ? rawLine.slice(0, -1) : rawLine
      if (!line || line.startsWith(':')) continue
      if (line.startsWith('event:')) {
        event = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).replace(/^ /, ''))
      }
    }
    if (!dataLines.length) return
    try {
      const payload = JSON.parse(dataLines.join('\n'))
      if (event === 'message') handlers.onMessage?.(payload)
      else if (event === 'decision') handlers.onDecision?.(payload)
    } catch {
      // 忽略不完整或格式异常的单帧
    }
  }

  const connect = async () => {
    if (stopped) return
    controller = new AbortController()
    try {
      const userStore = useUserStore()
      const headers: Record<string, string> = { Accept: 'text/event-stream' }
      if (userStore.token) headers.Authorization = `Bearer ${userStore.token}`
      const resp = await fetch(`${base}/bot/live/stream`, { headers, signal: controller.signal })
      if (!resp.ok || !resp.body) throw new Error(`HTTP ${resp.status}`)
      handlers.onStatus?.('connected')
      retryDelay = 1000
      const reader = resp.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      while (!stopped) {
        const { value, done } = await reader.read()
        if (done) break
        buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n')
        let idx = buffer.indexOf('\n\n')
        while (idx >= 0) {
          const frame = buffer.slice(0, idx)
          buffer = buffer.slice(idx + 2)
          parseFrame(frame)
          idx = buffer.indexOf('\n\n')
        }
      }
      if (!stopped) throw new Error('stream ended')
    } catch {
      if (stopped) return
      handlers.onStatus?.('reconnecting')
      retryTimer = window.setTimeout(() => {
        retryDelay = Math.min(retryDelay * 2, 8000)
        void connect()
      }, retryDelay)
    }
  }

  void connect()

  return () => {
    stopped = true
    if (retryTimer != null) clearTimeout(retryTimer)
    controller?.abort()
    handlers.onStatus?.('closed')
  }
}
