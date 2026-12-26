import { get, post } from './request'
import type { ReplyMarkers, TraceUsage } from './botLive'

export interface SandboxPrefill {
  groupId: number
  groupName: string | null
  effectivePresetKey: string
  profilePresetKey: string | null
  snapshot: string
  memberCount: number
  groupEnabled: boolean
  chatter: boolean
  dryRun: boolean
  voiceAll: boolean
  wakeWords: string[]
  selfId: number
}

export interface SandboxRequest {
  groupId?: number | null
  presetKey?: string | null
  systemPromptOverride?: string | null
  senderName?: string
  message: string
  simulateAt?: boolean
  context?: string | null
}

export interface SandboxResult {
  time: number
  totalLatencyMs: number
  triggered: boolean
  triggerSignal: string
  triggerLabel: string
  triggerDetail: string
  outcome: string
  outcomeLabel: string
  rawReply: string | null
  reply: string | null
  markers: ReplyMarkers | null
  latencyMs: number
  usage: TraceUsage | null
  error: string | null
  personaPresetKey: string
  systemPrompt: string | null
  userPrompt: string | null
}

export function getSandboxPrefill(groupId?: number | null): Promise<SandboxPrefill> {
  return get('/bot/sandbox/prefill', { params: groupId ? { groupId } : {} })
}

export function simulateSandbox(data: SandboxRequest): Promise<SandboxResult> {
  return post('/bot/sandbox/simulate', data, { timeout: 120_000 })
}
