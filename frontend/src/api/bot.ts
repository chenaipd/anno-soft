import { get, del } from './request'

/** 表情库单条（后端 bot_sticker 表）：url 为 NapCat 多媒体直链，rkey 过期会加载失败（裂图） */
export interface BotSticker {
  id: number
  fileKey: string
  summary: string | null
  url: string
  sourceChat: string | null
  hitCount: number
  lastSeen: string
}

export interface BotStickerPage {
  total: number
  items: BotSticker[]
}

export function listBotStickers(page: number, size: number): Promise<BotStickerPage> {
  return get('/bot/stickers', { params: { page, size } })
}

export function deleteBotSticker(id: number): Promise<void> {
  return del(`/bot/stickers/${id}`)
}

/** 批量删除：返回后端实际删除条数（去重过滤后生效的那部分） */
export function deleteBotStickersBatch(ids: number[]): Promise<number> {
  return del('/bot/stickers', { params: { ids: ids.join(',') } })
}
