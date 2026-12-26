<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowRight,
  ChatRound,
  MagicStick,
  Picture,
  Refresh,
  Search,
  Top,
} from '@element-plus/icons-vue'
import { listDecisions, listLiveGroups, listLiveMessages, openBotLiveStream } from '@/api/botLive'
import type { DecisionTrace, LiveGroup, LiveMessage } from '@/api/botLive'

const route = useRoute()
const router = useRouter()

const AVATAR_GRADIENTS = [
  'linear-gradient(135deg, #ff4d6d, #ff8fa3)',
  'linear-gradient(135deg, #6ec6e8, #4a8fe7)',
  'linear-gradient(135deg, #4ade80, #22a699)',
  'linear-gradient(135deg, #fbbf24, #f97316)',
  'linear-gradient(135deg, #a78bfa, #6d5bd0)',
  'linear-gradient(135deg, #f472b6, #c084fc)',
  'linear-gradient(135deg, #38bdf8, #818cf8)',
  'linear-gradient(135deg, #fb7185, #f43f5e)',
]

const groups = ref<LiveGroup[]>([])
const groupsLoading = ref(true)
const groupKeyword = ref('')
const activeChatId = ref<number | null>(null)
const messages = ref<LiveMessage[]>([])
const historyLoading = ref(false)
const decisionsByLogId = ref<Record<number, DecisionTrace>>({})
const proactiveEvents = ref<DecisionTrace[]>([])
const streamStatus = ref<'connected' | 'reconnecting' | 'closed'>('closed')
const autoScroll = ref(true)
const atBottom = ref(true)
const timelineRef = ref<HTMLElement | null>(null)
const pendingMessages = ref<LiveMessage[]>([])
let stopStream: (() => void) | null = null
let historySeq = 0

const filteredGroups = computed(() => {
  const kw = groupKeyword.value.trim().toLowerCase()
  if (!kw) return groups.value
  return groups.value.filter(
    (g) => String(g.groupId).includes(kw) || (g.groupName ?? '').toLowerCase().includes(kw),
  )
})

const activeGroup = computed(
  () => groups.value.find((g) => g.groupId === activeChatId.value) ?? null,
)

const activeTitle = computed(() => {
  if (activeGroup.value?.groupName) return activeGroup.value.groupName
  return activeChatId.value ? `群 ${activeChatId.value}` : '未选择群聊'
})

const statusText = computed(() => {
  if (streamStatus.value === 'connected') return '实时连接中'
  if (streamStatus.value === 'reconnecting') return '重连中…'
  return '已断开'
})

function gradientFor(seed: number | null | undefined): string {
  const idx = Math.abs(Number(seed) || 0) % AVATAR_GRADIENTS.length
  return AVATAR_GRADIENTS[idx]
}

function initialOf(name: string | null | undefined, fallback = '?'): string {
  const text = (name ?? '').trim()
  return text ? text.slice(0, 1).toUpperCase() : fallback
}

function cleanText(content: string | null | undefined): string {
  if (!content) return ''
  return content
    .replace(/\[CQ:image,[^\]]*\]/g, '')
    .replace(/\[CQ:record,[^\]]*\]/g, '')
    .replace(/\[CQ:video,[^\]]*\]/g, '')
    .replace(/\[CQ:face,[^\]]*\]/g, '')
    .replace(/\[CQ:at,[^\]]*?qq=[^,\]]+[^\]]*\]/g, '')
    .replace(/\[CQ:reply,[^\]]*\]/g, '')
    .replace(/\[CQ:[^\]]*\]/g, '')
    .replace(/&amp;/g, '&')
    .replace(/&#91;/g, '[')
    .replace(/&#93;/g, ']')
    .replace(/&#44;/g, ',')
    .replace(/\s+/g, ' ')
    .trim()
}

interface VoiceInfo {
  isVoice: boolean
  emotion: string | null
  text: string
}

function splitVoice(content: string | null | undefined): VoiceInfo {
  if (!content) return { isVoice: false, emotion: null, text: '' }
  const match = content.match(/^\s*\[语音(?::([^\]]+))?\]\s*/)
  if (!match) return { isVoice: false, emotion: null, text: content }
  return { isVoice: true, emotion: match[1] ?? null, text: content.slice(match[0].length) }
}

function voiceOf(msg: LiveMessage): VoiceInfo {
  return splitVoice(msg.content)
}

function cleanMessage(msg: LiveMessage): string {
  return cleanText(voiceOf(msg).text)
}

function formatClock(ms: number): string {
  if (!ms) return '—'
  const d = new Date(ms)
  return d.toLocaleTimeString('zh-CN', { hour12: false, hour: '2-digit', minute: '2-digit' })
}

function shortTime(ms: number): string {
  if (!ms) return ''
  const d = new Date(ms)
  const now = new Date()
  if (d.toDateString() === now.toDateString()) return formatClock(ms)
  return `${d.getMonth() + 1}/${d.getDate()}`
}

function dayKey(ms: number): string {
  const d = new Date(ms)
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`
}

function dayLabel(ms: number): string {
  if (!ms) return ''
  const d = new Date(ms)
  const now = new Date()
  const yesterday = new Date(now)
  yesterday.setDate(now.getDate() - 1)
  if (d.toDateString() === now.toDateString()) {
    return `今天 · ${d.getMonth() + 1}月${d.getDate()}日`
  }
  if (d.toDateString() === yesterday.toDateString()) return '昨天'
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`
}

function showDay(index: number): boolean {
  if (index === 0) return true
  return dayKey(messages.value[index].messageTime) !== dayKey(messages.value[index - 1].messageTime)
}

function previewOf(msg: LiveMessage): string {
  const voice = splitVoice(msg.content)
  const text = cleanText(voice.text)
  if (voice.isVoice) {
    const label = `[语音${voice.emotion ? `:${voice.emotion}` : ''}]`
    const body = text ? text.length > 40 ? `${text.slice(0, 40)}…` : text : ''
    return `${label}${body ? ` ${body}` : ''}`
  }
  if (text) return text.length > 48 ? `${text.slice(0, 48)}…` : text
  if (msg.media.length) return msg.media.some((m) => m.type === 'record') ? '[语音]' : '[图片]'
  return '（空消息）'
}

function upsertGroup(msg: LiveMessage) {
  const idx = groups.value.findIndex((g) => g.groupId === msg.chatId)
  if (idx >= 0) {
    const existing = groups.value[idx]
    const updated: LiveGroup = {
      ...existing,
      lastTime: msg.messageTime,
      messageCount: existing.messageCount + 1,
      lastPreview: previewOf(msg),
      lastDirection: msg.direction,
      lastStatus: msg.status,
    }
    const next = [...groups.value]
    next.splice(idx, 1)
    next.unshift(updated)
    groups.value = next
  } else {
    groups.value = [
      {
        groupId: msg.chatId,
        groupName: null,
        presetKey: null,
        lastTime: msg.messageTime,
        messageCount: 1,
        lastPreview: previewOf(msg),
        lastDirection: msg.direction,
        lastStatus: msg.status,
      },
      ...groups.value,
    ]
  }
}

function appendMessage(msg: LiveMessage) {
  if (messages.value.some((m) => m.id === msg.id)) return
  messages.value = [...messages.value, msg].sort(
    (a, b) => a.messageTime - b.messageTime || a.id - b.id,
  )
  scrollToBottomIfFollowing()
}

function handleLiveMessage(msg: LiveMessage) {
  if (msg.sessionType !== 'group') return
  upsertGroup(msg)
  if (msg.chatId !== activeChatId.value) return
  if (historyLoading.value) {
    pendingMessages.value = [...pendingMessages.value, msg]
    return
  }
  appendMessage(msg)
}

function handleLiveDecision(trace: DecisionTrace) {
  if (trace.groupId !== activeChatId.value) return
  if (trace.source === 'proactive' || trace.messageLogId == null) {
    if (!proactiveEvents.value.some((t) => t.id === trace.id)) {
      proactiveEvents.value = [...proactiveEvents.value, trace]
      scrollToBottomIfFollowing()
    }
    return
  }
  decisionsByLogId.value = { ...decisionsByLogId.value, [trace.messageLogId]: trace }
}

function outcomeTone(outcome: string): string {
  switch (outcome) {
    case 'replied':
    case 'sent':
      return 'ok'
    case 'dry_run':
      return 'cyan'
    case 'silent':
      return 'violet'
    case 'blocked':
      return 'warn'
    case 'failed':
    case 'error':
      return 'danger'
    default:
      return 'muted'
  }
}

function decisionTone(trace: DecisionTrace): string {
  return outcomeTone(trace.outcome)
}

function decisionLabel(trace: DecisionTrace): string {
  return trace.outcomeLabel || trace.outcome
}

function decisionDetail(trace: DecisionTrace): string {
  if (trace.outcome === 'replied' || trace.outcome === 'dry_run') {
    const parts: string[] = []
    if (trace.latencyMs != null) parts.push(`${(trace.latencyMs / 1000).toFixed(1)}s`)
    if (trace.usage?.totalTokens != null) parts.push(`${trace.usage.totalTokens} tok`)
    if (trace.markers?.voice) parts.push('语音')
    if (trace.markers?.sticker) parts.push('表情')
    if (trace.markers?.drawPrompt) parts.push('画图')
    if (trace.markers?.musicQuery) parts.push('音乐')
    if (trace.markers?.singQuery) parts.push('点唱')
    return parts.join(' · ')
  }
  const halt = trace.layers.find((l) => l.key === trace.haltStage)
  return halt?.detail ?? ''
}

function hasDecisionChip(logId: number): boolean {
  const trace = decisionsByLogId.value[logId]
  if (!trace) return false
  return trace.outcome !== 'ignored' && trace.outcome !== 'disabled'
}

function traceFor(logId: number): DecisionTrace | null {
  return decisionsByLogId.value[logId] ?? null
}

function decisionToneFor(logId: number): string {
  const trace = traceFor(logId)
  return trace ? decisionTone(trace) : 'muted'
}

function decisionLabelFor(logId: number): string {
  const trace = traceFor(logId)
  return trace ? decisionLabel(trace) : ''
}

function decisionDetailFor(logId: number): string {
  const trace = traceFor(logId)
  return trace ? decisionDetail(trace) : ''
}

function openTrace(trace: DecisionTrace | null) {
  if (!trace) return
  void router.push({ path: '/dashboard/decisions', query: { id: trace.id } })
}

function openTraceByLogId(logId: number) {
  openTrace(traceFor(logId))
}

function isNearBottom(el: HTMLElement): boolean {
  return el.scrollHeight - el.scrollTop - el.clientHeight < 56
}

function scrollToBottom(force = false) {
  const el = timelineRef.value
  if (!el) return
  if (!force && !autoScroll.value) return
  el.scrollTop = el.scrollHeight
  atBottom.value = true
}

function scrollToBottomIfFollowing() {
  if (!autoScroll.value) return
  void nextTick(() => scrollToBottom())
}

function onTimelineScroll() {
  const el = timelineRef.value
  if (!el) return
  const near = isNearBottom(el)
  atBottom.value = near
  if (near) {
    if (!autoScroll.value) autoScroll.value = true
  } else if (autoScroll.value) {
    autoScroll.value = false
  }
}

function jumpToLatest() {
  autoScroll.value = true
  scrollToBottom(true)
}

watch(autoScroll, (v) => {
  if (v) {
    void nextTick(() => scrollToBottom(true))
  }
})

async function loadGroups() {
  groupsLoading.value = true
  try {
    groups.value = await listLiveGroups(50)
  } finally {
    groupsLoading.value = false
  }
}

async function loadHistory(chatId: number) {
  const seq = ++historySeq
  historyLoading.value = true
  pendingMessages.value = []
  decisionsByLogId.value = {}
  proactiveEvents.value = []
  messages.value = []
  try {
    const [rows, recentTraces] = await Promise.all([
      listLiveMessages(chatId, 80),
      listDecisions({ limit: 200, groupId: chatId }).catch(() => [] as DecisionTrace[]),
    ])
    if (seq !== historySeq) return
    const merged = [...rows]
    for (const pending of pendingMessages.value) {
      if (!merged.some((m) => m.id === pending.id)) merged.push(pending)
    }
    merged.sort((a, b) => a.messageTime - b.messageTime || a.id - b.id)
    messages.value = merged
    pendingMessages.value = []

    const historyMap: Record<number, DecisionTrace> = {}
    const historyProactive: DecisionTrace[] = []
    for (const trace of [...recentTraces].reverse()) {
      if (trace.source === 'proactive' || trace.messageLogId == null) {
        historyProactive.push(trace)
      } else {
        historyMap[trace.messageLogId] = trace
      }
    }
    decisionsByLogId.value = { ...historyMap, ...decisionsByLogId.value }
    const mergedProactive = [...proactiveEvents.value]
    for (const trace of historyProactive) {
      if (!mergedProactive.some((t) => t.id === trace.id)) mergedProactive.push(trace)
    }
    mergedProactive.sort((a, b) => a.time - b.time)
    proactiveEvents.value = mergedProactive

    await nextTick()
    scrollToBottom(true)
  } finally {
    if (seq === historySeq) historyLoading.value = false
  }
}

async function selectGroup(groupId: number) {
  if (activeChatId.value === groupId && messages.value.length > 0) return
  activeChatId.value = groupId
  autoScroll.value = true
  await loadHistory(groupId)
}

async function refreshActive() {
  await loadGroups()
  if (activeChatId.value && groups.value.some((g) => g.groupId === activeChatId.value)) {
    await loadHistory(activeChatId.value)
  } else if (groups.value.length > 0) {
    await selectGroup(groups.value[0].groupId)
  } else {
    activeChatId.value = null
    messages.value = []
  }
}

onMounted(async () => {
  stopStream = openBotLiveStream({
    onMessage: handleLiveMessage,
    onDecision: handleLiveDecision,
    onStatus: (s) => {
      streamStatus.value = s
    },
  })
  await loadGroups()
  const wanted = Number(route.query.chatId)
  const target = groups.value.find((g) => g.groupId === wanted) ?? groups.value[0]
  if (target) {
    await selectGroup(target.groupId)
  }
})

onBeforeUnmount(() => {
  stopStream?.()
  stopStream = null
})
</script>

<template>
  <div class="live-page">
    <!-- 左侧：活跃群列表 -->
    <aside class="panel groups-panel">
      <div class="groups-head">
        <div class="groups-title">
          <span class="live-dot" :class="streamStatus"></span>
          <span>群聊会话</span>
          <span class="groups-count">{{ groups.length }}</span>
        </div>
        <el-button
          size="small"
          text
          :icon="Refresh"
          :loading="groupsLoading"
          class="icon-btn"
          @click="refreshActive"
        />
      </div>
      <div class="search-wrap">
        <el-icon class="search-icon"><Search /></el-icon>
        <input v-model="groupKeyword" class="search-input" placeholder="搜索群名 / 群号" />
      </div>
      <div class="groups-list">
        <div v-if="groupsLoading && groups.length === 0" class="side-state">加载中…</div>
        <div v-else-if="filteredGroups.length === 0" class="side-state">
          {{ groups.length === 0 ? '还没有群消息记录' : '没有匹配的群' }}
        </div>
        <button
          v-for="g in filteredGroups"
          :key="g.groupId"
          class="group-item"
          :class="{ active: g.groupId === activeChatId }"
          type="button"
          :title="`群号 ${g.groupId}`"
          @click="selectGroup(g.groupId)"
        >
          <span class="group-avatar" :style="{ background: gradientFor(g.groupId) }">
            {{ initialOf(g.groupName, '群') }}
          </span>
          <span class="group-main">
            <span class="group-line">
              <span class="group-name">{{ g.groupName || `群 ${g.groupId}` }}</span>
              <span class="group-time">{{ shortTime(g.lastTime) }}</span>
            </span>
            <span class="group-preview">
              <span v-if="g.lastDirection === 'out'" class="bot-prefix">Anno:</span>
              <span class="preview-text">{{ g.lastPreview || '（暂无内容）' }}</span>
            </span>
            <span class="group-meta">
              <span class="meta-chip">{{ g.messageCount }} 条</span>
              <span v-if="g.presetKey" class="meta-chip accent">{{ g.presetKey }}</span>
              <span v-if="g.lastStatus === 'dry_run'" class="meta-chip warn">dry-run</span>
            </span>
          </span>
        </button>
      </div>
      <div class="groups-foot">
        <span class="foot-hint">SSE 实时推送 · 新消息自动流入</span>
      </div>
    </aside>

    <!-- 右侧：聊天时间线 -->
    <section class="panel chat-panel">
      <header class="chat-header">
        <div class="chat-title">
          <span class="group-avatar lg" :style="{ background: gradientFor(activeChatId) }">
            {{ initialOf(activeTitle, '群') }}
          </span>
          <div class="chat-title-text">
            <div class="chat-name">{{ activeTitle }}</div>
            <div class="chat-sub">
              <span v-if="activeChatId" class="mono">群 {{ activeChatId }}</span>
              <span v-if="activeChatId">· {{ messages.length }} 条消息</span>
              <span v-if="activeGroup?.presetKey">· 人格 {{ activeGroup.presetKey }}</span>
            </div>
          </div>
        </div>
        <div class="chat-actions">
          <span class="stream-pill" :class="streamStatus">
            <i class="stream-dot"></i>{{ statusText }}
          </span>
          <label class="auto-scroll-toggle">
            <el-switch v-model="autoScroll" size="small" />
            <span>自动滚动</span>
          </label>
          <el-button
            size="small"
            circle
            :icon="Refresh"
            :loading="historyLoading"
            class="icon-btn"
            title="刷新"
            @click="refreshActive"
          />
        </div>
      </header>

      <div
        ref="timelineRef"
        class="timeline"
        @scroll.passive="onTimelineScroll"
      >
        <div v-if="!activeChatId" class="timeline-state big">
          <el-icon class="state-icon"><ChatRound /></el-icon>
          <p class="state-title">选择一个群，开始实时监看</p>
          <p class="state-sub">左侧列出 bot 记录过的活跃群；也可以先去沙箱模拟一条消息看效果</p>
          <el-button type="primary" size="small" :icon="MagicStick" @click="router.push('/dashboard/sandbox')">
            打开 Bot 沙箱
          </el-button>
        </div>
        <div v-else-if="historyLoading && messages.length === 0" class="timeline-state">
          正在载入历史消息…
        </div>
        <div v-else-if="messages.length === 0 && proactiveEvents.length === 0" class="timeline-state">
          <el-icon class="state-icon"><ChatRound /></el-icon>
          <p class="state-title">这个群还没有消息</p>
          <p class="state-sub">群成员发消息后，这里会像群聊一样实时滚动出现</p>
        </div>

        <template v-for="(msg, index) in messages" :key="msg.id">
          <div v-if="showDay(index)" class="day-sep">
            <span>{{ dayLabel(msg.messageTime) }}</span>
          </div>
          <div class="msg-row" :class="msg.direction === 'out' ? 'out' : 'in'">
            <span
              class="msg-avatar"
              :style="{ background: gradientFor(msg.direction === 'out' ? 7 : msg.senderId) }"
            >
              {{ msg.direction === 'out' ? 'A' : initialOf(msg.senderNickname, '?') }}
            </span>
            <div class="msg-body">
              <div class="msg-meta">
                <span class="msg-sender">
                  {{ msg.direction === 'out' ? 'Anno' : msg.senderNickname || '未知群友' }}
                </span>
                <span class="msg-time">{{ formatClock(msg.messageTime) }}</span>
                <span v-if="msg.direction === 'out' && msg.status === 'dry_run'" class="msg-flag dry">
                  演练
                </span>
                <span v-if="msg.direction === 'out' && msg.status === 'failed'" class="msg-flag fail">
                  发送失败
                </span>
              </div>
              <div class="bubble" :class="{ out: msg.direction === 'out' }">
                <div v-if="voiceOf(msg).isVoice" class="voice-badge">
                  <span class="voice-bars"><i></i><i></i><i></i></span>
                  语音{{ voiceOf(msg).emotion ? ` · ${voiceOf(msg).emotion}` : '' }}
                </div>
                <div v-if="cleanMessage(msg)" class="bubble-text">{{ cleanMessage(msg) }}</div>
                <div v-if="msg.media.length" class="media-grid">
                  <template v-for="(m, mi) in msg.media" :key="mi">
                    <el-image
                      v-if="m.type === 'image'"
                      :src="m.url"
                      fit="cover"
                      class="msg-image"
                      :preview-src-list="[m.url]"
                      preview-teleported
                      hide-on-click-modal
                    >
                      <template #error>
                        <div class="media-broken">
                          <el-icon><Picture /></el-icon>
                          <span>图片已过期</span>
                        </div>
                      </template>
                    </el-image>
                    <audio v-else-if="m.type === 'record'" controls preload="none" :src="m.url" class="msg-audio" />
                    <video v-else-if="m.type === 'video'" controls preload="metadata" :src="m.url" class="msg-video" />
                    <a v-else :href="m.url" target="_blank" rel="noopener" class="media-link">媒体文件</a>
                  </template>
                </div>
                <div v-if="msg.imageDesc" class="vision-chip">
                  <el-icon><Picture /></el-icon>
                  <span>{{ msg.imageDesc }}</span>
                </div>
              </div>
              <button
                v-if="hasDecisionChip(msg.id)"
                type="button"
                class="decision-chip"
                :class="decisionToneFor(msg.id)"
                @click="openTraceByLogId(msg.id)"
              >
                <span class="chip-badge">{{ decisionLabelFor(msg.id) }}</span>
                <span class="chip-detail">{{ decisionDetailFor(msg.id) }}</span>
                <el-icon class="chip-arrow"><ArrowRight /></el-icon>
              </button>
            </div>
          </div>
        </template>

        <div
          v-for="trace in proactiveEvents"
          :key="`pro-${trace.id}`"
          class="proactive-event"
        >
          <span class="pro-tag">主动说话</span>
          <button
            type="button"
            class="decision-chip inline"
            :class="decisionTone(trace)"
            @click="openTrace(trace)"
          >
            <span class="chip-badge">{{ decisionLabel(trace) }}</span>
            <span class="chip-detail">{{ decisionDetail(trace) }}</span>
            <el-icon class="chip-arrow"><ArrowRight /></el-icon>
          </button>
        </div>
      </div>

      <button
        v-if="activeChatId && !atBottom"
        type="button"
        class="jump-latest"
        @click="jumpToLatest"
      >
        <el-icon><Top /></el-icon>
        回到最新
      </button>
    </section>
  </div>
</template>

<style scoped>
.live-page {
  height: calc(100vh - 108px);
  min-height: 580px;
  max-width: 1500px;
  width: 100%;
  margin: 0 auto;
  display: grid;
  grid-template-columns: 296px minmax(0, 1fr);
  gap: 16px;
}

.panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(14px);
  overflow: hidden;
}

/* ---------- 左侧群列表 ---------- */
.groups-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 16px 10px;
}

.groups-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: #f5f5f7;
}

.groups-count {
  font-size: 11px;
  font-weight: 600;
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.07);
  border-radius: 999px;
  padding: 1px 7px;
}

.live-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #6b6b85;
}

.live-dot.connected {
  background: #4ade80;
  box-shadow: 0 0 10px rgba(74, 222, 128, 0.8);
  animation: breathe 2s ease-in-out infinite;
}

.live-dot.reconnecting {
  background: #fbbf24;
  box-shadow: 0 0 8px rgba(251, 191, 36, 0.7);
}

@keyframes breathe {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.45;
  }
}

.icon-btn {
  color: #9a9ab0;
}

.icon-btn:hover {
  color: #f5f5f7;
}

.search-wrap {
  position: relative;
  margin: 0 14px 10px;
}

.search-icon {
  position: absolute;
  left: 11px;
  top: 50%;
  transform: translateY(-50%);
  color: #6b6b85;
  font-size: 14px;
}

.search-input {
  width: 100%;
  height: 34px;
  padding: 0 12px 0 32px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(10, 10, 22, 0.55);
  color: #f5f5f7;
  font-size: 12.5px;
  outline: none;
  transition: border-color 0.2s ease;
}

.search-input:focus {
  border-color: rgba(110, 198, 232, 0.45);
}

.search-input::placeholder {
  color: #5e5e78;
}

.groups-list {
  flex: 1;
  overflow-y: auto;
  padding: 2px 10px 10px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.groups-list::-webkit-scrollbar,
.timeline::-webkit-scrollbar {
  width: 5px;
}

.groups-list::-webkit-scrollbar-thumb,
.timeline::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.12);
  border-radius: 5px;
}

.side-state {
  color: #7c7c96;
  font-size: 12.5px;
  text-align: center;
  padding: 28px 8px;
}

.group-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  padding: 10px 10px;
  border: 1px solid transparent;
  border-radius: 12px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  color: inherit;
  transition: background-color 0.18s ease, border-color 0.18s ease;
}

.group-item:hover {
  background: rgba(255, 255, 255, 0.045);
}

.group-item.active {
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.13), rgba(110, 198, 232, 0.08));
  border-color: rgba(255, 77, 109, 0.32);
  box-shadow: 0 0 0 1px rgba(255, 77, 109, 0.08), 0 8px 24px -16px rgba(255, 77, 109, 0.6);
}

.group-avatar {
  flex-shrink: 0;
  width: 38px;
  height: 38px;
  border-radius: 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  font-weight: 700;
  color: #fff;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.25);
}

.group-avatar.lg {
  width: 42px;
  height: 42px;
  border-radius: 13px;
  font-size: 17px;
}

.group-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.group-line {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px;
}

.group-name {
  font-size: 13px;
  font-weight: 600;
  color: #f5f5f7;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-time {
  flex-shrink: 0;
  font-size: 10.5px;
  color: #6b6b85;
}

.group-preview {
  display: flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  font-size: 11.5px;
  color: #9a9ab0;
}

.bot-prefix {
  flex-shrink: 0;
  color: #ff8fa3;
  font-weight: 600;
}

.preview-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.group-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-top: 1px;
}

.meta-chip {
  font-size: 10px;
  color: #8e8ea8;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.06);
  border-radius: 5px;
  padding: 0 5px;
  line-height: 16px;
}

.meta-chip.accent {
  color: #6ec6e8;
  background: rgba(110, 198, 232, 0.09);
  border-color: rgba(110, 198, 232, 0.2);
}

.meta-chip.warn {
  color: #fbbf24;
  background: rgba(251, 191, 36, 0.09);
  border-color: rgba(251, 191, 36, 0.22);
}

.groups-foot {
  padding: 10px 16px;
  border-top: 1px solid rgba(255, 255, 255, 0.05);
}

.foot-hint {
  font-size: 10.5px;
  color: #5e5e78;
}

/* ---------- 右侧聊天面板 ---------- */
.chat-panel {
  position: relative;
  background:
    radial-gradient(circle at 18% 8%, rgba(255, 77, 109, 0.08), transparent 42%),
    radial-gradient(circle at 86% 92%, rgba(110, 198, 232, 0.08), transparent 46%),
    rgba(10, 11, 22, 0.42);
}

.chat-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  background: rgba(255, 255, 255, 0.02);
  backdrop-filter: blur(10px);
}

.chat-title {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.chat-title-text {
  min-width: 0;
}

.chat-name {
  font-size: 14.5px;
  font-weight: 600;
  color: #f5f5f7;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-sub {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 2px;
  font-size: 11.5px;
  color: #7c7c96;
}

.chat-sub .mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.chat-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
}

.stream-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 999px;
  padding: 4px 10px;
}

.stream-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #6b6b85;
}

.stream-pill.connected {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.28);
  background: rgba(74, 222, 128, 0.08);
}

.stream-pill.connected .stream-dot {
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.85);
  animation: breathe 2s ease-in-out infinite;
}

.stream-pill.reconnecting {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.28);
  background: rgba(251, 191, 36, 0.08);
}

.stream-pill.reconnecting .stream-dot {
  background: #fbbf24;
}

.auto-scroll-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: #9a9ab0;
  cursor: pointer;
  user-select: none;
}

.timeline {
  flex: 1;
  overflow-y: auto;
  padding: 20px 22px 28px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  position: relative;
  background-image: radial-gradient(rgba(255, 255, 255, 0.035) 1px, transparent 1px);
  background-size: 22px 22px;
}

.timeline-state {
  margin: auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  color: #8e8ea8;
  font-size: 13px;
  text-align: center;
  padding: 48px 16px;
}

.timeline-state.big {
  gap: 10px;
}

.state-icon {
  font-size: 40px;
  color: #4a4a63;
  margin-bottom: 4px;
}

.state-title {
  font-size: 14px;
  font-weight: 600;
  color: #d4d4e3;
}

.state-sub {
  font-size: 12px;
  color: #7c7c96;
  max-width: 320px;
  line-height: 1.7;
  margin-bottom: 6px;
}

.day-sep {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 6px 0 2px;
  color: #6b6b85;
  font-size: 11px;
}

.day-sep::before,
.day-sep::after {
  content: '';
  flex: 1;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.08), transparent);
}

.day-sep span {
  padding: 2px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.06);
  white-space: nowrap;
}

.msg-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  animation: msg-in 0.26s ease both;
}

.msg-row.out {
  flex-direction: row-reverse;
}

@keyframes msg-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.msg-avatar {
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 700;
  color: #fff;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.25);
  margin-top: 18px;
}

.msg-body {
  max-width: min(76%, 620px);
  display: flex;
  flex-direction: column;
  gap: 5px;
  align-items: flex-start;
}

.msg-row.out .msg-body {
  align-items: flex-end;
}

.msg-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 11px;
  color: #7c7c96;
}

.msg-row.out .msg-meta {
  flex-direction: row-reverse;
}

.msg-sender {
  font-size: 11.5px;
  font-weight: 600;
  color: #c9c9dd;
}

.msg-time {
  color: #6b6b85;
}

.msg-flag {
  font-size: 10px;
  border-radius: 4px;
  padding: 0 5px;
  line-height: 15px;
}

.msg-flag.dry {
  color: #fbbf24;
  background: rgba(251, 191, 36, 0.12);
  border: 1px solid rgba(251, 191, 36, 0.25);
}

.msg-flag.fail {
  color: #fda4af;
  background: rgba(244, 63, 94, 0.14);
  border: 1px solid rgba(244, 63, 94, 0.3);
}

.bubble {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 9px 13px;
  border-radius: 5px 15px 15px 15px;
  background: rgba(255, 255, 255, 0.055);
  border: 1px solid rgba(255, 255, 255, 0.09);
  color: #f1f1f7;
  box-shadow: 0 8px 20px -18px rgba(0, 0, 0, 0.8);
}

.bubble.out {
  border-radius: 15px 5px 15px 15px;
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.2), rgba(110, 198, 232, 0.13) 70%, rgba(167, 139, 250, 0.12));
  border-color: rgba(255, 77, 109, 0.32);
  box-shadow: 0 10px 26px -20px rgba(255, 77, 109, 0.8);
}

.bubble-text {
  font-size: 13.5px;
  line-height: 1.65;
  word-break: break-word;
  white-space: pre-wrap;
}

.voice-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  align-self: flex-start;
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.3px;
  color: #fda4af;
  background: rgba(255, 77, 109, 0.12);
  border: 1px solid rgba(255, 77, 109, 0.26);
  border-radius: 999px;
  padding: 2px 8px;
}

.voice-bars {
  display: inline-flex;
  align-items: flex-end;
  gap: 1.5px;
  height: 9px;
}

.voice-bars i {
  width: 1.5px;
  border-radius: 1px;
  background: #fda4af;
  animation: voice-bar 0.9s ease-in-out infinite;
}

.voice-bars i:nth-child(1) {
  height: 40%;
}

.voice-bars i:nth-child(2) {
  height: 90%;
  animation-delay: 0.15s;
}

.voice-bars i:nth-child(3) {
  height: 60%;
  animation-delay: 0.3s;
}

@keyframes voice-bar {
  0%,
  100% {
    transform: scaleY(0.5);
  }
  50% {
    transform: scaleY(1);
  }
}

.media-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.msg-image {
  max-width: 240px;
  max-height: 260px;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(0, 0, 0, 0.25);
}

.msg-image :deep(img) {
  display: block;
  max-width: 240px;
  max-height: 260px;
  object-fit: cover;
}

.media-broken {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  width: 140px;
  height: 84px;
  color: #7c7c96;
  font-size: 11px;
  background: rgba(255, 255, 255, 0.04);
}

.msg-audio {
  height: 34px;
  max-width: 260px;
}

.msg-video {
  max-width: 280px;
  max-height: 240px;
  border-radius: 10px;
}

.media-link {
  font-size: 12px;
  color: #6ec6e8;
}

.vision-chip {
  display: inline-flex;
  align-items: flex-start;
  gap: 5px;
  font-size: 11.5px;
  line-height: 1.5;
  color: #9bd8ef;
  background: rgba(110, 198, 232, 0.08);
  border: 1px solid rgba(110, 198, 232, 0.22);
  border-radius: 8px;
  padding: 5px 8px;
}

.vision-chip .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}

.decision-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  padding: 3px 8px 3px 6px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(15, 15, 30, 0.6);
  color: #b6b6cc;
  font-size: 11px;
  cursor: pointer;
  transition: border-color 0.18s ease, transform 0.18s ease, background-color 0.18s ease;
}

.decision-chip:hover {
  transform: translateY(-1px);
  background: rgba(255, 255, 255, 0.06);
}

.chip-badge {
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 5px;
  background: rgba(255, 255, 255, 0.07);
  white-space: nowrap;
}

.chip-detail {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: #8e8ea8;
}

.chip-arrow {
  font-size: 11px;
  color: #6b6b85;
  flex-shrink: 0;
}

.decision-chip.ok {
  border-color: rgba(74, 222, 128, 0.3);
}
.decision-chip.ok .chip-badge {
  color: #86efac;
  background: rgba(74, 222, 128, 0.12);
}

.decision-chip.cyan {
  border-color: rgba(110, 198, 232, 0.32);
}
.decision-chip.cyan .chip-badge {
  color: #7dd3fc;
  background: rgba(110, 198, 232, 0.12);
}

.decision-chip.violet {
  border-color: rgba(167, 139, 250, 0.32);
}
.decision-chip.violet .chip-badge {
  color: #c4b5fd;
  background: rgba(167, 139, 250, 0.12);
}

.decision-chip.warn {
  border-color: rgba(251, 191, 36, 0.32);
}
.decision-chip.warn .chip-badge {
  color: #fcd34d;
  background: rgba(251, 191, 36, 0.12);
}

.decision-chip.danger {
  border-color: rgba(244, 63, 94, 0.36);
}
.decision-chip.danger .chip-badge {
  color: #fda4af;
  background: rgba(244, 63, 94, 0.14);
}

.decision-chip.inline {
  background: transparent;
  border-style: dashed;
}

.proactive-event {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 6px;
  margin: 2px 0;
}

.pro-tag {
  font-size: 10.5px;
  color: #c4b5fd;
  background: rgba(167, 139, 250, 0.12);
  border: 1px solid rgba(167, 139, 250, 0.25);
  border-radius: 999px;
  padding: 2px 8px;
}

.jump-latest {
  position: absolute;
  right: 22px;
  bottom: 18px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 6px 12px;
  border-radius: 999px;
  border: 1px solid rgba(110, 198, 232, 0.35);
  background: rgba(16, 22, 38, 0.92);
  color: #9bd8ef;
  font-size: 11.5px;
  cursor: pointer;
  box-shadow: 0 10px 24px -12px rgba(0, 0, 0, 0.8);
  backdrop-filter: blur(8px);
}

@media (max-width: 1080px) {
  .live-page {
    grid-template-columns: 240px minmax(0, 1fr);
  }
  .auto-scroll-toggle span {
    display: none;
  }
}

@media (max-width: 820px) {
  .live-page {
    height: auto;
    grid-template-columns: 1fr;
  }
  .chat-panel {
    min-height: 70vh;
  }
}
</style>
