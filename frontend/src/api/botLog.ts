import { get } from './request'

export interface BotMessageLog {
  id: number
  sessionType: string
  chatIdMasked: string
  senderIdMasked: string
  senderNickname: string | null
  direction: string
  status: string
  contentPreview: string
  content: string | null
  imageDesc: string | null
  hasMedia: boolean
  messageId: number | null
  messageTime: string | null
  createTime: string | null
}

export interface PageResult<T> {
  total: number
  page: number
  size: number
  records: T[]
}

export interface BotMessageQuery {
  page: number
  size: number
  sessionType?: string
  direction?: string
  status?: string
  keyword?: string
  hasImageDesc?: boolean
  startTime?: string
  endTime?: string
  masked?: boolean
}

export function listBotMessages(params: BotMessageQuery): Promise<PageResult<BotMessageLog>> {
  return get('/bot/messages', {
    params: {
      ...params,
      masked: params.masked ?? true,
    },
  })
}
