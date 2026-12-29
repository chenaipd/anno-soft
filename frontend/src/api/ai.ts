import { useUserStore } from '@/stores/user'
import { get } from '@/api/request'
import { IS_DEMO } from '@/demo/isDemo'

/** 聊天消息（role 固定为对话双方） */
export interface ChatMessage {
  id: string
  role: 'user' | 'assistant'
  content: string
  /** ISO 时间 */
  time: string
}

/** 一段历史对话 */
export interface Conversation {
  id: string
  title: string
  messages: ChatMessage[]
  createdAt: string
  updatedAt: string
}

/** 可选对话模型（后端 anno.ai.chat.models 白名单，不含端点与 key） */
export interface ChatModelOption {
  id: string
  label: string
}

export function fetchChatModels(): Promise<ChatModelOption[]> {
  return get<ChatModelOption[]>('/ai/models')
}

export interface StreamChatOptions {
  /** 对话模型 id（白名单内）；不传用后端默认（列表首项） */
  model?: string
  /** 中断流（用户点停止） */
  signal?: AbortSignal
  /** 每收到一个 token 回调一次 */
  onToken: (token: string) => void
}

/**
 * 流式聊天（SSE）：走原生 fetch + ReadableStream，不能用 axios 封装——
 * request.ts 有 10s 超时且响应拦截器按 R<T> 解析，而本接口是 text/event-stream 事件流。
 *也不用 EventSource（无法携带 Authorization 头）。
 */
export async function streamChat(message: string, { model, signal, onToken }: StreamChatOptions): Promise<void> {
  if (IS_DEMO) {
    const { streamDemoChat } = await import('@/demo/mockServer')
    return streamDemoChat(message, { model, signal, onToken })
  }
  const userStore = useUserStore()
  const response = await fetch(`${import.meta.env.VITE_API_BASE_URL}/ai/chat/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${userStore.token}`,
    },
    body: JSON.stringify({ message, model }),
    signal,
  })
  if (!response.ok || !response.body) {
    throw new Error(`请求失败（HTTP ${response.status}）`)
  }

  // 后端在流开始前出错时（如模型连不上），全局异常处理器返回 HTTP 200 + R JSON 而非 SSE——
  // 不拦住的话按空流静默结束，用户发消息后没有任何反馈
  const contentType = response.headers.get('content-type') ?? ''
  if (!contentType.includes('text/event-stream')) {
    const text = await response.text()
    let message = ''
    try {
      message = JSON.parse(text)?.message ?? ''
    } catch {
      // 响应体不是 JSON 时按原文兜底
    }
    throw new Error(message || `响应格式异常（${contentType || '无 Content-Type'}）`)
  }

  // SSE 解析：按空行分帧，剥 data: 前缀（兼容 "data:x" 与 "data: x" 两种形式）
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let gotEvent = false
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      const events = buffer.split('\n\n')
      buffer = events.pop() ?? '' // 最后一段可能不完整，留在 buffer
      for (const event of events) {
        const data = event
          .split('\n')
          .filter((line) => line.startsWith('data:'))
          .map((line) => line.slice('data:'.length).replace(/^ /, ''))
          .join('\n')
        if (!data) continue
        gotEvent = true
        // 后端把 token 用 Jackson JSON 编码后放入 data（引号包裹 + 换行转义，
        // 解决换行 token 与 SSE 事件边界混淆导致 markdown 空行丢失的问题）
        try {
          onToken(JSON.parse(data))
        } catch {
          onToken(data) // 兜底：非 JSON 负载按原文
        }
      }
    }
  } finally {
    reader.releaseLock()
  }
  // 流已按 SSE 建立但一个事件都没到就结束（如模型端连接失败发生在首包前）：
  // 上层无法区分"正常空回复"与"故障"，这里统一按错误抛出，避免发消息后无声无息
  if (!gotEvent) {
    throw new Error('模型没有返回内容，请稍后重试')
  }
}
