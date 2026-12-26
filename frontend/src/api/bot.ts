import { get, del, post, put } from './request'

/** 表情库单条（后端 bot_sticker 表）：url 为协议端直链（rkey 仅作补拉来源），展示走本地代理 imageUrl */
export interface BotSticker {
  id: number
  fileKey: string
  summary: string | null
  url: string
  sourceChat: string | null
  hitCount: number
  lastSeen: string
  hasLocal: boolean
  imageUrl: string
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

/** AI 人格预设（bot_ai_preset）：改完即时生效 */
export interface BotPreset {
  id: number
  presetKey: string
  name: string
  systemPrompt: string
  enabled: boolean
  updateTime: string
}

export interface PresetSave {
  presetKey: string
  name: string
  systemPrompt: string
  enabled?: boolean
}

export function listPresets(): Promise<BotPreset[]> {
  return get('/bot/presets')
}

export function createPreset(data: PresetSave): Promise<BotPreset> {
  return post('/bot/presets', data)
}

export function updatePreset(id: number, data: PresetSave): Promise<BotPreset> {
  return put(`/bot/presets/${id}`, data)
}

export function deletePreset(id: number): Promise<void> {
  return del(`/bot/presets/${id}`)
}

/** 群档案（bot_group_profile）：关系/话题/备注，改完即时生效 */
export interface GroupProfile {
  groupId: number
  groupName: string | null
  presetKey: string | null
  relations: string | null
  topics: string | null
  notes: string | null
  updateTime: string
}

export interface GroupProfileSave {
  groupName?: string
  presetKey?: string
  relations?: string
  topics?: string
  notes?: string
}

export function listGroupProfiles(): Promise<GroupProfile[]> {
  return get('/bot/group-profiles')
}

export function saveGroupProfile(groupId: number, data: GroupProfileSave): Promise<GroupProfile> {
  return put(`/bot/group-profiles/${groupId}`, data)
}

/** 群成员档案（bot_group_member）：persona/notes 人工维护，其余事件自动刷新 */
export interface GroupMember {
  id: number
  memberQq: number
  displayName: string
  role: string | null
  persona: string | null
  notes: string | null
  lastSeen: string | null
}

export function listGroupMembers(groupId: number): Promise<GroupMember[]> {
  return get(`/bot/group-profiles/${groupId}/members`)
}

export function updateGroupMember(groupId: number, memberQq: number,
  data: { persona?: string; notes?: string }): Promise<void> {
  return put(`/bot/group-profiles/${groupId}/members/${memberQq}`, data)
}
