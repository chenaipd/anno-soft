import type { AxiosRequestConfig } from 'axios'
import type { ChatModelOption, StreamChatOptions } from '@/api/ai'
import type { BotPreset, BotSticker, GroupMember, GroupProfile, PresetSave } from '@/api/bot'
import type { BotLiveStreamHandlers, DecisionTrace, LiveGroup, LiveMessage } from '@/api/botLive'
import type { BotMessageLog, PageResult } from '@/api/botLog'
import type { HelloResult } from '@/api/demo'
import type { GuardOverview } from '@/api/guards'
import type { GalleryImageItem, ImageGalleryOverview, ImagePreviewResult } from '@/api/images'
import type { BotInsightsOverview } from '@/api/insights'
import type { KnowledgeDoc, KnowledgeStatus } from '@/api/knowledge'
import type { OnlineSession, RedisGuardsResult } from '@/api/monitor'
import type { BotMetrics, DashboardAggregateResult } from '@/api/ops'
import type { SandboxPrefill, SandboxRequest, SandboxResult } from '@/api/sandbox'
import type { SettingsDomain, SettingsSaveResult } from '@/api/settings'
import type { SingCoverItem, SingGenerateRequest, SingHistory, SingOptions, SingSearchResult, SingSongItem } from '@/api/sing'
import type { SystemHealthOverview } from '@/api/systemHealth'
import type { VoiceOptions, VoicePreview, VoicePreviewRequest } from '@/api/voice'
import type { LoginResult } from '@/types/api'
import {
  buildDemoArtSvg,
  buildDemoChimeBlobUrl,
  buildDemoChimeWav,
  buildDemoStickerSvg,
  bytesToBase64,
  svgToBlobUrl,
  svgToDataUrl,
} from './mockAssets'

/**
 * 纯前端在线演示 Mock 服务（仅在 VITE_DEMO_MODE=true 时加载）。
 * 所有群号、用户编号、昵称、日志与端点均为虚构示例数据，不含任何真实个人隐私信息。
 */

const DAY_MS = 86_400_000
const nowMs = () => Date.now()
const formatDate = (ms: number) => {
  const d = new Date(ms)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}
const formatDateTime = (ms: number) => {
  const d = new Date(ms)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${formatDate(ms)} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}
const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

// -------------------- 静态/可变示例数据（全部脱敏虚构） --------------------

const DEMO_GROUPS = [
  {
    groupId: 100001,
    groupName: '前端技术交流群（示例）',
    presetKey: 'tech-mentor',
    relations: '示例技术社群：成员经常交流 Vue 3、Spring Boot 4 与 AI 工程落地。',
    topics: 'Vite 构筑、虚拟线程、RAG 检索调优、界面动效',
    notes: '演练环境示例群，非真实群聊',
  },
  {
    groupId: 100002,
    groupName: 'AI 架构研习社（示例）',
    presetKey: 'warm-assistant',
    relations: '示例研习小组：聚焦大语言模型 Prompt 编排、向量库评估与语音合成。',
    topics: 'Embedding 模型、SSE 流式输出、Agent 工具调用',
    notes: '开启智能插话与上下文记忆演示',
  },
  {
    groupId: 100003,
    groupName: '周末开源茶话会（示例）',
    presetKey: 'concise-ops',
    relations: '轻松讨论开源项目、自动化运维与趣味点唱。',
    topics: '开源协作、Docker 轻量化部署、AI 生图与点唱',
    notes: '开启 Dry-Run 演练标记便于对比观察',
  },
]

const DEMO_MEMBERS: Record<number, GroupMember[]> = {
  100001: [
    { id: 1, memberQq: 800001, displayName: '林小雨', role: 'owner', persona: '前端架构爱好者，偏好简洁代码', notes: '示例群主', lastSeen: formatDateTime(nowMs() - 120_000) },
    { id: 2, memberQq: 800002, displayName: '陈思远', role: 'admin', persona: '后端与分布式实践者', notes: '关注虚拟线程压测', lastSeen: formatDateTime(nowMs() - 480_000) },
    { id: 3, memberQq: 800003, displayName: '周明轩', role: 'member', persona: '设计系统与交互动效控', notes: '经常提 UI 改进建议', lastSeen: formatDateTime(nowMs() - 960_000) },
  ],
  100002: [
    { id: 4, memberQq: 800004, displayName: '沈清歌', role: 'owner', persona: 'RAG 与检索评测方向', notes: '示例群管理员', lastSeen: formatDateTime(nowMs() - 300_000) },
    { id: 5, memberQq: 800005, displayName: '顾星河', role: 'member', persona: '语音合成与多模态玩家', notes: '常试听 TTS 情绪', lastSeen: formatDateTime(nowMs() - 1_500_000) },
  ],
  100003: [
    { id: 6, memberQq: 800006, displayName: '陆知行', role: 'owner', persona: 'DevOps 与可观测性工程师', notes: '关注 Redis 限流与健康检查', lastSeen: formatDateTime(nowMs() - 600_000) },
  ],
}

let demoPresets: BotPreset[] = [
  {
    id: 1,
    presetKey: 'tech-mentor',
    name: '技术架构顾问',
    systemPrompt: '你是 AnnoSoft 技术助手，回答清晰克制、结构化，善用示例说明前后端与 AI 工程方案。',
    enabled: true,
    updateTime: formatDateTime(nowMs() - 2 * DAY_MS),
  },
  {
    id: 2,
    presetKey: 'warm-assistant',
    name: '温暖日常伙伴',
    systemPrompt: '你是一位语气轻松友善的 AI 助手，擅长总结话题、结合知识库给出有温度的回复。',
    enabled: true,
    updateTime: formatDateTime(nowMs() - 5 * DAY_MS),
  },
  {
    id: 3,
    presetKey: 'concise-ops',
    name: '极简运维助手',
    systemPrompt: '用不超过三句话给出排查方向与风险提示，优先关注限流、配额与服务健康状态。',
    enabled: true,
    updateTime: formatDateTime(nowMs() - 9 * DAY_MS),
  },
]

let demoGroupProfiles: GroupProfile[] = DEMO_GROUPS.map((g, i) => ({
  ...g,
  updateTime: formatDateTime(nowMs() - (i + 1) * 3_600_000),
}))

let demoKnowledgeDocs: KnowledgeDoc[] = [
  { id: 101, fileName: 'AnnoSoft-模块化架构设计手册.md', chunkCount: 42, fileSize: 84_920, createTime: formatDateTime(nowMs() - 12 * DAY_MS) },
  { id: 102, fileName: 'RAG-向量检索与重排调优指南.md', chunkCount: 68, fileSize: 142_310, createTime: formatDateTime(nowMs() - 8 * DAY_MS) },
  { id: 103, fileName: 'SpringBoot4-虚拟线程并发实测.pdf', chunkCount: 54, fileSize: 428_500, createTime: formatDateTime(nowMs() - 4 * DAY_MS) },
  { id: 104, fileName: '机器人自保限流与防刷策略规范.md', chunkCount: 31, fileSize: 63_120, createTime: formatDateTime(nowMs() - 1 * DAY_MS) },
]

interface DemoArtSpec {
  item: GalleryImageItem
  title: string
  subtitle: string
  palette: [string, string, string]
}

const demoArtList: DemoArtSpec[] = [
  {
    item: {
      fileName: 'neon-skyline-01.svg',
      sizeBytes: 186_420,
      createdAt: nowMs() - 2 * 3_600_000,
      prompt: '赛博朋克雨夜天际线，粉青霓虹倒影，极简玻璃拟态氛围',
      url: '/api/bot/images/file/neon-skyline-01.svg',
    },
    title: 'Neon Skyline · 雨夜天际线',
    subtitle: 'cyberpunk dusk · rose & cyan glow',
    palette: ['#ff4d6d', '#ff8fab', '#6ec6e8'],
  },
  {
    item: {
      fileName: 'aurora-observatory-02.svg',
      sizeBytes: 214_880,
      createdAt: nowMs() - 8 * 3_600_000,
      prompt: '极光观测站与星空波形，深蓝夜空与柔光粒子',
      url: '/api/bot/images/file/aurora-observatory-02.svg',
    },
    title: 'Aurora Observatory · 极光星野',
    subtitle: 'deep space telemetry · starlight wave',
    palette: ['#38bdf8', '#6ec6e8', '#a78bfa'],
  },
  {
    item: {
      fileName: 'crystal-prism-03.svg',
      sizeBytes: 162_300,
      createdAt: nowMs() - 19 * 3_600_000,
      prompt: '折射光晕的水晶棱镜，柔紫与薄荷绿渐变',
      url: '/api/bot/images/file/crystal-prism-03.svg',
    },
    title: 'Crystal Prism · 棱镜极光',
    subtitle: 'refractive glass · mint & violet',
    palette: ['#34d399', '#6ee7b7', '#818cf8'],
  },
  {
    item: {
      fileName: 'sunset-harbor-04.svg',
      sizeBytes: 198_140,
      createdAt: nowMs() - 36 * 3_600_000,
      prompt: '黄昏海港剪影，琥珀余晖与微风波纹',
      url: '/api/bot/images/file/sunset-harbor-04.svg',
    },
    title: 'Sunset Harbor · 琥珀海港',
    subtitle: 'warm horizon · amber twilight',
    palette: ['#f97316', '#fbbf24', '#fb7185'],
  },
]

interface DemoStickerSpec {
  sticker: BotSticker
  emoji: string
  caption: string
  accent: string
}

let demoStickers: DemoStickerSpec[] = [
  { sticker: { id: 1, fileKey: 'demo-stk-01', summary: '收到安排', url: 'demo://sticker/1', sourceChat: '100***01', hitCount: 38, lastSeen: formatDateTime(nowMs() - 900_000), hasLocal: true, imageUrl: '/api/bot/stickers/1/image' }, emoji: '✨', caption: '收到安排！', accent: '#ff4d6d' },
  { sticker: { id: 2, fileKey: 'demo-stk-02', summary: '检索思考中', url: 'demo://sticker/2', sourceChat: '100***02', hitCount: 29, lastSeen: formatDateTime(nowMs() - 1_800_000), hasLocal: true, imageUrl: '/api/bot/stickers/2/image' }, emoji: '🧠', caption: '检索思考中…', accent: '#6ec6e8' },
  { sticker: { id: 3, fileKey: 'demo-stk-03', summary: '状态全绿', url: 'demo://sticker/3', sourceChat: '100***01', hitCount: 24, lastSeen: formatDateTime(nowMs() - 4_200_000), hasLocal: true, imageUrl: '/api/bot/stickers/3/image' }, emoji: '🚀', caption: '服务全绿！', accent: '#4ade80' },
  { sticker: { id: 4, fileKey: 'demo-stk-04', summary: '灵感来了', url: 'demo://sticker/4', sourceChat: '100***02', hitCount: 19, lastSeen: formatDateTime(nowMs() - 8_400_000), hasLocal: true, imageUrl: '/api/bot/stickers/4/image' }, emoji: '💡', caption: '灵感拉满', accent: '#fbbf24' },
  { sticker: { id: 5, fileKey: 'demo-stk-05', summary: '点歌时间', url: 'demo://sticker/5', sourceChat: '100***03', hitCount: 15, lastSeen: formatDateTime(nowMs() - 14_000_000), hasLocal: true, imageUrl: '/api/bot/stickers/5/image' }, emoji: '🎧', caption: '进入点唱模式', accent: '#a78bfa' },
  { sticker: { id: 6, fileKey: 'demo-stk-06', summary: '限流保护', url: 'demo://sticker/6', sourceChat: '100***03', hitCount: 11, lastSeen: formatDateTime(nowMs() - 25_000_000), hasLocal: true, imageUrl: '/api/bot/stickers/6/image' }, emoji: '🛡️', caption: '冷却保护中', accent: '#38bdf8' },
  { sticker: { id: 7, fileKey: 'demo-stk-07', summary: '喝杯咖啡', url: 'demo://sticker/7', sourceChat: '100***01', hitCount: 9, lastSeen: formatDateTime(nowMs() - 42_000_000), hasLocal: true, imageUrl: '/api/bot/stickers/7/image' }, emoji: '☕', caption: '歇一会儿吧', accent: '#fb7185' },
  { sticker: { id: 8, fileKey: 'demo-stk-08', summary: '晚安好梦', url: 'demo://sticker/8', sourceChat: '100***02', hitCount: 7, lastSeen: formatDateTime(nowMs() - 68_000_000), hasLocal: true, imageUrl: '/api/bot/stickers/8/image' }, emoji: '🌙', caption: '晚安好梦', accent: '#818cf8' },
]

const DEMO_SONGS: SingSongItem[] = [
  { id: 9001, title: 'Starlight Horizon (Demo)', artist: 'Aurora Synth Lab', durationMs: 218_000 },
  { id: 9002, title: '晴空微风曲 (示例伴奏)', artist: 'Studio Echo', durationMs: 242_000 },
  { id: 9003, title: 'Midnight Neon Drive', artist: 'Cyber Wave Project', durationMs: 196_000 },
  { id: 9004, title: '星野协奏曲 (Demo)', artist: 'Anno Acoustic', durationMs: 231_000 },
]

let demoSingHistory: SingCoverItem[] = [
  {
    fileName: 'demo-cover-starlight.wav',
    url: '/api/bot/sing/file/demo-cover-starlight.wav',
    title: 'Starlight Horizon (Demo)',
    artist: 'Aurora Synth Lab',
    songId: 9001,
    voiceId: 'starlight-v1',
    startSec: 42,
    durationSec: 45,
    diffusionSteps: 45,
    sizeBytes: 342_180,
    elapsedMs: 18_420,
    createdAt: nowMs() - 3 * 3_600_000,
  },
  {
    fileName: 'demo-cover-breeze.wav',
    url: '/api/bot/sing/file/demo-cover-breeze.wav',
    title: '晴空微风曲 (示例伴奏)',
    artist: 'Studio Echo',
    songId: 9002,
    voiceId: 'aurora-v2',
    startSec: 56,
    durationSec: 50,
    diffusionSteps: 40,
    sizeBytes: 389_600,
    elapsedMs: 21_150,
    createdAt: nowMs() - 14 * 3_600_000,
  },
]

let demoOnlineSessions: OnlineSession[] = [
  { userId: 1001, username: 'demo-visitor', jti: 'demo-jti-current-01', loginTime: nowMs() - 180_000 },
  { userId: 1002, username: 'demo-auditor', jti: 'demo-jti-readonly-02', loginTime: nowMs() - 1_450_000 },
]

let demoSettingsDomains: SettingsDomain[] = [
  {
    key: 'ai',
    title: 'AI 对话与模型',
    description: '控制对话模型白名单、流式响应与上下文窗口（演示模式密钥已隐藏）',
    pendingRestart: false,
    fields: [
      { name: 'ai.enabled', label: '启用 AI 对话模块', type: 'BOOL', description: '关闭后不装配对话与流式接口', options: [], min: null, max: null, restart: true, secret: false, defaultValue: true, value: true },
      { name: 'ai.defaultModel', label: '默认对话模型', type: 'ENUM', description: '未指定模型时的兜底选项', options: ['deepseek-chat', 'qwen-plus', 'gpt-4o-mini'], min: null, max: null, restart: false, secret: false, defaultValue: 'deepseek-chat', value: 'deepseek-chat' },
      { name: 'ai.temperature', label: '采样温度', type: 'DECIMAL', description: '值越高回复越具创造性，建议 0.4 ~ 0.9', options: [], min: 0, max: 2, restart: false, secret: false, defaultValue: 0.7, value: 0.7 },
      { name: 'ai.apiKey', label: '模型 API Key', type: 'SECRET', description: '演示模式已脱敏保护，留空保持不变', options: [], min: null, max: null, restart: false, secret: true, defaultValue: '', value: 'sk-demo-••••••••••••' },
    ],
  },
  {
    key: 'rag',
    title: 'RAG 知识库检索',
    description: '向量化模型、切片召回数量与相似度阈值配置',
    pendingRestart: false,
    fields: [
      { name: 'rag.enabled', label: '启用知识库增强', type: 'BOOL', description: '提问前先检索本地向量库片段', options: [], min: null, max: null, restart: false, secret: false, defaultValue: true, value: true },
      { name: 'rag.embeddingModel', label: 'Embedding 模型', type: 'TEXT', description: '用于文档切块与查询向量化', options: [], min: null, max: null, restart: true, secret: false, defaultValue: 'BAAI/bge-m3', value: 'BAAI/bge-m3' },
      { name: 'rag.topK', label: '召回片段数 Top-K', type: 'INT', description: '单次对话最多拼接的参考段落数', options: [], min: 1, max: 12, restart: false, secret: false, defaultValue: 4, value: 4 },
    ],
  },
  {
    key: 'bot',
    title: '机器人治理与自保',
    description: '群聊频率限制、冷却时间、智能插话与静默演练开关',
    pendingRestart: false,
    fields: [
      { name: 'bot.groupEnabled', label: '启用群聊响应', type: 'BOOL', description: '总开关，关闭后群聊仅审计不回复', options: [], min: null, max: null, restart: false, secret: false, defaultValue: true, value: true },
      { name: 'bot.repliesPerMinute', label: '每分钟回复上限', type: 'INT', description: '单群滑动窗口防刷阈值', options: [], min: 1, max: 30, restart: false, secret: false, defaultValue: 6, value: 6 },
      { name: 'bot.cooldownSeconds', label: '连续回复冷却（秒）', type: 'INT', description: '两次回复间的最小间隔', options: [], min: 0, max: 120, restart: false, secret: false, defaultValue: 8, value: 8 },
      { name: 'bot.dailyQuota', label: '单群每日额度', type: 'INT', description: '避免长对话消耗过多 Token', options: [], min: 10, max: 1000, restart: false, secret: false, defaultValue: 180, value: 180 },
      { name: 'bot.wakeWords', label: '唤醒关键词', type: 'LIST_TEXT', description: '命中任意词即触发响应', options: [], min: null, max: null, restart: false, secret: false, defaultValue: ['anno', '小助手'], value: ['anno', '小助手', 'ai'] },
    ],
  },
]

// -------------------- 构造实时群聊与决策追踪示例 --------------------

function buildInitialLiveData() {
  const base = nowMs() - 25 * 60_000
  const messagesByChat: Record<number, LiveMessage[]> = {
    100001: [
      { id: 5001, sessionType: 'group', chatId: 100001, senderId: 800001, senderNickname: '林小雨', direction: 'inbound', status: 'ok', content: '@AnnoDemo 帮我总结一下 Spring Boot 4 配合 JDK 21 虚拟线程的适用场景', imageDesc: null, media: [], messageId: 91001, messageTime: base, createTime: base },
      { id: 5002, sessionType: 'group', chatId: 100001, senderId: 800000, senderNickname: 'AnnoDemo Bot', direction: 'outbound', status: 'ok', content: '虚拟线程特别适合高并发 I/O 密集场景（如聚合多路 HTTP、RAG 向量检索、数据库查询）。在阻塞等待期间会自动挂起并释放载体线程，同样内存下吞吐量提升非常明显。', imageDesc: null, media: [], messageId: 91002, messageTime: base + 1_450, createTime: base + 1_450 },
      { id: 5003, sessionType: 'group', chatId: 100001, senderId: 800002, senderNickname: '陈思远', direction: 'inbound', status: 'ok', content: '那 CPU 密集计算呢？比如本地跑加密或者图像编码', imageDesc: null, media: [], messageId: 91003, messageTime: base + 180_000, createTime: base + 180_000 },
      { id: 5004, sessionType: 'group', chatId: 100001, senderId: 800003, senderNickname: '周明轩', direction: 'inbound', status: 'ok', content: '顺便看下数据看板里的并发对比模块，可以直接压测感受下差距', imageDesc: null, media: [], messageId: 91004, messageTime: base + 320_000, createTime: base + 320_000 },
      { id: 5005, sessionType: 'group', chatId: 100001, senderId: 800000, senderNickname: 'AnnoDemo Bot', direction: 'outbound', status: 'ok', content: '没错～纯 CPU 密集任务并不会因为虚拟线程变快，依然受限于物理核心数，建议放进独立计算线程池；I/O 聚合类任务交给虚拟线程最划算！', imageDesc: null, media: [], messageId: 91005, messageTime: base + 321_900, createTime: base + 321_900 },
    ],
    100002: [
      { id: 5101, sessionType: 'group', chatId: 100002, senderId: 800004, senderNickname: '沈清歌', direction: 'inbound', status: 'ok', content: '小助手，知识库里关于 BAAI/bge-m3 的切片建议是多少 token？', imageDesc: null, media: [], messageId: 92001, messageTime: base + 420_000, createTime: base + 420_000 },
      { id: 5102, sessionType: 'group', chatId: 100002, senderId: 800000, senderNickname: 'AnnoDemo Bot', direction: 'outbound', status: 'ok', content: '根据知识库《RAG-向量检索与重排调优指南.md》，中文技术文档建议按 350~500 字符切块并保留 15% 重叠窗口，配合 Top-K=4 兼顾召回精度与上下文长度。', imageDesc: null, media: [], messageId: 92002, messageTime: base + 421_620, createTime: base + 421_620 },
      { id: 5103, sessionType: 'group', chatId: 100002, senderId: 800005, senderNickname: '顾星河', direction: 'inbound', status: 'ok', content: '收到，待会去语音试听页测一下不同情绪的合成延迟', imageDesc: null, media: [], messageId: 92003, messageTime: base + 640_000, createTime: base + 640_000 },
    ],
    100003: [
      { id: 5201, sessionType: 'group', chatId: 100003, senderId: 800006, senderNickname: '陆知行', direction: 'inbound', status: 'ok', content: '周末茶话会开启 Dry-Run 演练，试试只记录决策不实际发群消息', imageDesc: null, media: [], messageId: 93001, messageTime: base + 840_000, createTime: base + 840_000 },
      { id: 5202, sessionType: 'group', chatId: 100003, senderId: 800000, senderNickname: 'AnnoDemo Bot', direction: 'outbound', status: 'dry_run', content: '[Dry-Run 演练] 已生成候选回复并完成全链路记录，未推送至外部协议端。', imageDesc: null, media: [], messageId: 93002, messageTime: base + 841_240, createTime: base + 841_240 },
    ],
  }

  const decisions: DecisionTrace[] = [
    {
      id: 'trace-demo-01',
      time: base + 1_450,
      messageLogId: 5001,
      source: 'group',
      groupId: 100001,
      groupName: '前端技术交流群（示例）',
      senderId: 800001,
      senderName: '林小雨',
      message: '@AnnoDemo 帮我总结一下 Spring Boot 4 配合 JDK 21 虚拟线程的适用场景',
      dryRun: false,
      triggerSignal: 'AT',
      triggerLabel: '@提及触发',
      layers: [
        { key: 'trigger', title: '触发判定', status: 'pass', detail: '命中 @机器人 强触发信号', meta: { signal: 'AT' } },
        { key: 'guard', title: '自保限流', status: 'pass', detail: '分钟窗口 2/6 · 冷却就绪 · 日配额 34/180', meta: { minuteUsed: 2, dailyUsed: 34 } },
        { key: 'rag', title: '知识库召回', status: 'pass', detail: '命中 2 条相关切片（SpringBoot4-虚拟线程并发实测.pdf）', meta: { hits: 2, topScore: 0.89 } },
        { key: 'llm', title: '大模型推理', status: 'pass', detail: 'deepseek-chat 耗时 1120ms · 412 tokens', meta: { model: 'deepseek-chat' } },
        { key: 'dispatch', title: '消息投递', status: 'pass', detail: '已发送纯文本回复至示例群 100001', meta: { dryRun: false } },
      ],
      outcome: 'REPLIED',
      outcomeLabel: '已回复',
      haltStage: null,
      reply: '虚拟线程特别适合高并发 I/O 密集场景（如聚合多路 HTTP、RAG 向量检索、数据库查询）…',
      rawReply: '虚拟线程特别适合高并发 I/O 密集场景（如聚合多路 HTTP、RAG 向量检索、数据库查询）…',
      markers: { voice: false, emotion: null, sticker: false, drawPrompt: null, musicQuery: null, singQuery: null },
      latencyMs: 1450,
      usage: { promptTokens: 298, completionTokens: 114, totalTokens: 412, model: 'deepseek-chat' },
      error: null,
    },
    {
      id: 'trace-demo-02',
      time: base + 421_620,
      messageLogId: 5101,
      source: 'group',
      groupId: 100002,
      groupName: 'AI 架构研习社（示例）',
      senderId: 800004,
      senderName: '沈清歌',
      message: '小助手，知识库里关于 BAAI/bge-m3 的切片建议是多少 token？',
      dryRun: false,
      triggerSignal: 'WAKE_WORD',
      triggerLabel: '唤醒词触发',
      layers: [
        { key: 'trigger', title: '触发判定', status: 'pass', detail: '命中唤醒词「小助手」', meta: { wakeWord: '小助手' } },
        { key: 'guard', title: '自保限流', status: 'pass', detail: '分钟窗口 1/6 · 冷却就绪 · 日配额 21/180', meta: { minuteUsed: 1, dailyUsed: 21 } },
        { key: 'rag', title: '知识库召回', status: 'pass', detail: '命中 3 条相关切片（RAG-向量检索与重排调优指南.md）', meta: { hits: 3, topScore: 0.93 } },
        { key: 'llm', title: '大模型推理', status: 'pass', detail: 'qwen-plus 耗时 980ms · 468 tokens', meta: { model: 'qwen-plus' } },
        { key: 'dispatch', title: '消息投递', status: 'pass', detail: '已发送知识库增强回复', meta: { dryRun: false } },
      ],
      outcome: 'REPLIED',
      outcomeLabel: '已回复',
      haltStage: null,
      reply: '根据知识库《RAG-向量检索与重排调优指南.md》，中文技术文档建议按 350~500 字符切块…',
      rawReply: '根据知识库《RAG-向量检索与重排调优指南.md》，中文技术文档建议按 350~500 字符切块…',
      markers: { voice: false, emotion: null, sticker: false, drawPrompt: null, musicQuery: null, singQuery: null },
      latencyMs: 1260,
      usage: { promptTokens: 342, completionTokens: 126, totalTokens: 468, model: 'qwen-plus' },
      error: null,
    },
    {
      id: 'trace-demo-03',
      time: base + 841_240,
      messageLogId: 5201,
      source: 'group',
      groupId: 100003,
      groupName: '周末开源茶话会（示例）',
      senderId: 800006,
      senderName: '陆知行',
      message: '周末茶话会开启 Dry-Run 演练，试试只记录决策不实际发群消息',
      dryRun: true,
      triggerSignal: 'CHATTER',
      triggerLabel: '智能插话判定',
      layers: [
        { key: 'trigger', title: '触发判定', status: 'pass', detail: '上下文活跃度达标，触发插话评估', meta: { signal: 'CHATTER' } },
        { key: 'guard', title: '自保限流', status: 'pass', detail: '所有限流阈值正常', meta: { minuteUsed: 1, dailyUsed: 9 } },
        { key: 'llm', title: '大模型推理', status: 'pass', detail: 'deepseek-chat 耗时 890ms · 286 tokens', meta: { model: 'deepseek-chat' } },
        { key: 'dispatch', title: '消息投递', status: 'skip', detail: '当前群启用了 Dry-Run 演练模式，拦截外部发送', meta: { dryRun: true } },
      ],
      outcome: 'DRY_RUN',
      outcomeLabel: '演练拦截',
      haltStage: 'dispatch',
      reply: '[Dry-Run 演练] 已生成候选回复并完成全链路记录，未推送至外部协议端。',
      rawReply: '[Dry-Run 演练] 已生成候选回复并完成全链路记录，未推送至外部协议端。',
      markers: { voice: false, emotion: 'calm', sticker: false, drawPrompt: null, musicQuery: null, singQuery: null },
      latencyMs: 1040,
      usage: { promptTokens: 210, completionTokens: 76, totalTokens: 286, model: 'deepseek-chat' },
      error: null,
    },
    {
      id: 'trace-demo-04',
      time: base + 960_000,
      messageLogId: null,
      source: 'group',
      groupId: 100001,
      groupName: '前端技术交流群（示例）',
      senderId: 800003,
      senderName: '周明轩',
      message: '哈哈哈哈确实',
      dryRun: false,
      triggerSignal: 'CHATTER',
      triggerLabel: '智能插话判定',
      layers: [
        { key: 'trigger', title: '触发判定', status: 'pass', detail: '进入轻量插话评估', meta: {} },
        { key: 'guard', title: '自保限流', status: 'block', detail: '距离上次回复仅 4s（冷却阈值 8s），主动静默保护', meta: { cooldownRemainSec: 4 } },
      ],
      outcome: 'BLOCKED',
      outcomeLabel: '限流静默',
      haltStage: 'guard',
      reply: null,
      rawReply: null,
      markers: null,
      latencyMs: 12,
      usage: null,
      error: null,
    },
  ]

  return { messagesByChat, decisions }
}

const liveState = buildInitialLiveData()

// -------------------- 数据生成辅助 --------------------

function buildMetrics(days: number): BotMetrics {
  const count = Math.min(days, 30)
  const dailyTrend = Array.from({ length: count }, (_, idx) => {
    const ms = nowMs() - (count - 1 - idx) * DAY_MS
    const wave = Math.sin(idx * 0.65) * 28 + Math.cos(idx * 0.3) * 16
    const inbound = Math.max(45, Math.round(135 + wave + (idx % 3) * 9))
    const outboundOk = Math.max(20, Math.round(inbound * 0.42))
    const outboundFailed = idx % 7 === 0 ? 2 : idx % 5 === 0 ? 1 : 0
    return { day: formatDate(ms), inbound, outboundOk, outboundFailed }
  })

  const totalInbound = dailyTrend.reduce((s, d) => s + d.inbound, 0)
  const totalOutbound = dailyTrend.reduce((s, d) => s + d.outboundOk, 0)
  const totalFailed = dailyTrend.reduce((s, d) => s + d.outboundFailed, 0)

  const hourlyDistribution = Array.from({ length: 24 }, (_, hour) => {
    const peak =
      hour >= 9 && hour <= 11 ? 88 :
      hour >= 14 && hour <= 17 ? 112 :
      hour >= 20 && hour <= 23 ? 168 :
      hour >= 0 && hour <= 6 ? 18 : 64
    return { hour, count: Math.round(peak + ((hour * 17) % 23)) }
  })

  return {
    summary: {
      totalMessages: totalInbound + totalOutbound + totalFailed,
      inboundOk: totalInbound,
      outboundOk: totalOutbound,
      outboundFailed: totalFailed,
      limitedCount: 19,
      dryRunCount: 27,
      failureRate: Number(((totalFailed / Math.max(1, totalOutbound + totalFailed)) * 100).toFixed(2)),
      visionDescribedCount: 84,
      groupMessages: Math.round((totalInbound + totalOutbound) * 0.86),
      privateMessages: Math.round((totalInbound + totalOutbound) * 0.14),
      knowledgeDocCount: demoKnowledgeDocs.length,
      knowledgeChunkCount: demoKnowledgeDocs.reduce((s, d) => s + d.chunkCount, 0),
      presetCount: demoPresets.length,
      ragStoreReady: true,
      embeddingModel: 'BAAI/bge-m3',
    },
    dailyTrend,
    hourlyDistribution,
    statusBreakdown: [
      { status: 'ok', direction: 'inbound', count: totalInbound },
      { status: 'ok', direction: 'outbound', count: totalOutbound },
      { status: 'dry_run', direction: 'outbound', count: 27 },
      { status: 'limited', direction: 'outbound', count: 19 },
      { status: 'failed', direction: 'outbound', count: totalFailed },
    ],
    sessionBreakdown: [
      { sessionType: 'group', count: Math.round((totalInbound + totalOutbound) * 0.86) },
      { sessionType: 'private', count: Math.round((totalInbound + totalOutbound) * 0.14) },
    ],
  }
}

function buildInsights(groupId: number | null, days: number): BotInsightsOverview {
  const span = Math.min(days, 30)
  const scale = groupId ? 0.42 : 1
  const dailyTrend = Array.from({ length: span }, (_, idx) => {
    const ms = nowMs() - (span - 1 - idx) * DAY_MS
    const inbound = Math.max(12, Math.round((118 + Math.sin(idx * 0.7) * 32) * scale))
    const outbound = Math.max(6, Math.round(inbound * 0.41))
    return { day: formatDate(ms), inbound, outbound }
  })

  const heatmap = []
  for (let weekday = 0; weekday < 7; weekday++) {
    for (let hour = 0; hour < 24; hour++) {
      const base =
        hour >= 20 && hour <= 23 ? 28 :
        hour >= 14 && hour <= 18 ? 19 :
        hour >= 9 && hour <= 12 ? 14 :
        hour <= 6 ? 2 : 9
      const weekendBoost = weekday >= 5 ? 6 : 0
      heatmap.push({
        weekday,
        hour,
        count: Math.max(0, Math.round((base + weekendBoost + ((weekday * 7 + hour * 5) % 9)) * scale)),
      })
    }
  }

  const inboundSum = dailyTrend.reduce((s, d) => s + d.inbound, 0)
  const outboundSum = dailyTrend.reduce((s, d) => s + d.outbound, 0)

  return {
    generatedAt: nowMs(),
    groupId,
    days,
    summary: {
      total: inboundSum + outboundSum,
      inbound: inboundSum,
      outbound: outboundSum,
      activeDays: span,
      busiestHour: 21,
      busiestHourCount: Math.round(284 * scale),
      topSender: '林小雨',
      topSenderCount: Math.round(312 * scale),
      firstTime: formatDateTime(nowMs() - span * DAY_MS),
      lastTime: formatDateTime(nowMs() - 120_000),
    },
    dailyTrend,
    heatmap,
    topSenders: [
      { name: '林小雨', count: Math.round(312 * scale) },
      { name: '陈思远', count: Math.round(268 * scale) },
      { name: '沈清歌', count: Math.round(224 * scale) },
      { name: '周明轩', count: Math.round(189 * scale) },
      { name: '顾星河', count: Math.round(156 * scale) },
      { name: '陆知行', count: Math.round(134 * scale) },
    ],
    contentTypes: [
      { type: 'text', count: Math.round(920 * scale) },
      { type: 'image', count: Math.round(184 * scale) },
      { type: 'voice', count: Math.round(76 * scale) },
      { type: 'sticker', count: Math.round(142 * scale) },
      { type: 'command', count: Math.round(64 * scale) },
    ],
    decisions: {
      total: Math.round(480 * scale),
      replied: Math.round(296 * scale),
      dryRun: Math.round(32 * scale),
      silent: Math.round(98 * scale),
      blocked: Math.round(24 * scale),
      ignored: Math.round(27 * scale),
      error: Math.max(1, Math.round(3 * scale)),
      avgLatencyMs: 1180,
      totalTokens: Math.round(184_200 * scale),
    },
    groups: [
      { groupId: 100001, groupName: '前端技术交流群（示例）', messageCount: 1642 },
      { groupId: 100002, groupName: 'AI 架构研习社（示例）', messageCount: 1128 },
      { groupId: 100003, groupName: '周末开源茶话会（示例）', messageCount: 684 },
    ],
  }
}

function buildMessageLogs(): BotMessageLog[] {
  const templates = [
    { sessionType: 'group', chat: '100***01', sender: '800***01', nick: '林小雨', dir: 'inbound', status: 'ok', text: '@AnnoDemo 对比一下 JDK 21 虚拟线程与常规线程池的差异', img: null, media: false },
    { sessionType: 'group', chat: '100***01', sender: '800***00', nick: 'AnnoDemo Bot', dir: 'outbound', status: 'ok', text: '虚拟线程由 JVM 调度，I/O 阻塞时自动让出载体线程，非常适合高并发 HTTP / RAG 聚合场景。', img: null, media: false },
    { sessionType: 'group', chat: '100***02', sender: '800***04', nick: '沈清歌', dir: 'inbound', status: 'ok', text: '小助手，帮我查一下知识库里 bge-m3 的切片重叠比例建议', img: null, media: false },
    { sessionType: 'group', chat: '100***02', sender: '800***00', nick: 'AnnoDemo Bot', dir: 'outbound', status: 'ok', text: '检索到《RAG-向量检索与重排调优指南.md》：推荐 350~500 字符切块并保留约 15% 重叠。', img: null, media: false },
    { sessionType: 'group', chat: '100***03', sender: '800***06', nick: '陆知行', dir: 'inbound', status: 'ok', text: '上传了一张架构拓扑图，看看模块解耦设计是否清晰', img: '一张深色背景的微服务架构示意图，展示前端、网关、Spring Boot 与向量库之间的连接关系', media: true },
    { sessionType: 'group', chat: '100***03', sender: '800***00', nick: 'AnnoDemo Bot', dir: 'outbound', status: 'dry_run', text: '[Dry-Run] 架构分层清晰，建议在外部协议端出口增加熔断与限流保护。', img: null, media: false },
    { sessionType: 'private', chat: '800***02', sender: '800***02', nick: '陈思远', dir: 'inbound', status: 'ok', text: '测试私聊接口连通性与限流窗口', img: null, media: false },
    { sessionType: 'private', chat: '800***02', sender: '800***00', nick: 'AnnoDemo Bot', dir: 'outbound', status: 'ok', text: '私聊通道正常！当前分钟窗口计数 1/10，各项核心服务均在线。', img: null, media: false },
    { sessionType: 'group', chat: '100***01', sender: '800***03', nick: '周明轩', dir: 'inbound', status: 'ok', text: '连发测试消息验证自保冷却逻辑', img: null, media: false },
    { sessionType: 'group', chat: '100***01', sender: '800***00', nick: 'AnnoDemo Bot', dir: 'outbound', status: 'limited', text: '触发 8 秒冷却保护，本次跳过回复以防止刷屏。', img: null, media: false },
  ]

  const list: BotMessageLog[] = []
  for (let round = 0; round < 3; round++) {
    templates.forEach((t, idx) => {
      const id = 7000 + round * 10 + idx + 1
      const ts = nowMs() - (round * 10 + idx) * 420_000
      list.push({
        id,
        sessionType: t.sessionType,
        chatIdMasked: t.chat,
        senderIdMasked: t.sender,
        senderNickname: t.nick,
        direction: t.dir,
        status: t.status,
        contentPreview: t.text.slice(0, 48),
        content: t.text,
        imageDesc: t.img,
        hasMedia: t.media,
        messageId: 88000 + id,
        messageTime: formatDateTime(ts),
        createTime: formatDateTime(ts),
      })
    })
  }
  return list
}

const demoMessageLogs = buildMessageLogs()

// -------------------- 统一 Mock 路由分发 --------------------

export async function handleDemoRequest(config: AxiosRequestConfig): Promise<unknown> {
  const method = (config.method ?? 'get').toUpperCase()
  const rawUrl = (config.url ?? '').replace(/^\/api/, '')
  const path = rawUrl.split('?')[0]
  const params = (config.params ?? {}) as Record<string, unknown>
  const body = (typeof config.data === 'string' ? safeJson(config.data) : config.data) as Record<string, unknown> | undefined

  // 模拟真实轻量网络响应，让骨架屏/加载态自然过渡
  await sleep(120)

  // 1. 认证与基础演示接口
  if (method === 'POST' && path === '/auth/login') {
    const res: LoginResult = {
      token: 'demo-preview-token',
      username: String(body?.username || 'Demo 访客'),
    }
    return res
  }

  if (method === 'GET' && path === '/demo/hello') {
    const res: HelloResult = {
      message: '欢迎体验 AnnoSoft 在线演示环境（所有数据均为脱敏模拟，零后端直出）',
      userId: 1001,
      time: formatDateTime(nowMs()),
    }
    return res
  }

  // 2. 数据看板 & 并发聚合压测
  if (method === 'GET' && path === '/bot/metrics') {
    const days = Number(params.days) || 30
    return buildMetrics(days)
  }

  if (method === 'GET' && path === '/dashboard/aggregate') {
    const mode = params.mode === 'virtual' ? 'virtual' : 'pool'
    const threads = Math.max(1, Number(params.threads) || 3)
    const tasks = Math.max(1, Number(params.tasks) || 2)
    const isVirtual = mode === 'virtual'
    const simulatedDelay = isVirtual ? 220 : Math.min(900, 480 + tasks * 90)
    await sleep(simulatedDelay)

    const panelNames = ['指标汇总', 'RAG 向量状态', 'Redis 限流快照']
    const panels = []
    for (let t = 0; t < tasks; t++) {
      for (let p = 0; p < panelNames.length; p++) {
        panels.push({
          panel: `${panelNames[p]} #${t + 1}`,
          ok: true,
          detail: isVirtual ? '虚拟线程挂起零阻塞完成' : `固定池 worker-${(t * 3 + p) % threads + 1} 排队完成`,
          costMillis: isVirtual ? 180 + ((p * 17 + t * 11) % 35) : 210 + ((p * 23 + t * 41) % 75),
          threadName: isVirtual ? `virtual-demo-${t * 3 + p + 1}` : `pool-worker-${(t * 3 + p) % threads + 1}`,
        })
      }
    }
    const res: DashboardAggregateResult = {
      mode,
      elapsedMillis: isVirtual ? 215 + tasks * 12 : Math.round((tasks * 3) / threads * 215),
      serverThread: isVirtual ? 'tomcat-vt-demo-01' : 'http-nio-8080-exec-4',
      panels,
      workerThreads: Array.from(new Set(panels.map((p) => p.threadName).filter(Boolean) as string[])),
    }
    return res
  }

  // 3. 群聊洞察
  if (method === 'GET' && path === '/bot/insights/overview') {
    const gid = params.groupId ? Number(params.groupId) : null
    const days = Number(params.days) || 30
    return buildInsights(gid, days)
  }

  // 4. AI 对话模型列表
  if (method === 'GET' && path === '/ai/models') {
    const models: ChatModelOption[] = [
      { id: 'deepseek-chat', label: 'DeepSeek-V3（在线演示模拟）' },
      { id: 'qwen-plus', label: 'Qwen-Plus（在线演示模拟）' },
      { id: 'gpt-4o-mini', label: 'GPT-4o-mini（在线演示模拟）' },
    ]
    return models
  }

  // 5. 知识库管理
  if (method === 'GET' && path === '/knowledge/status') {
    const status: KnowledgeStatus = {
      ragEnabled: true,
      ragStoreReady: true,
      storePath: '/opt/anno-soft/data/rag-store（示例路径）',
      embeddingModel: 'BAAI/bge-m3',
      docCount: demoKnowledgeDocs.length,
      chunkCount: demoKnowledgeDocs.reduce((s, d) => s + d.chunkCount, 0),
    }
    return status
  }

  if (method === 'GET' && path === '/knowledge/docs') {
    return [...demoKnowledgeDocs]
  }

  if (method === 'POST' && path === '/knowledge/docs') {
    const formData = config.data instanceof FormData ? config.data : null
    const file = formData?.get('file')
    const fileName = file instanceof File ? file.name : `demo-upload-${Date.now().toString().slice(-4)}.md`
    const fileSize = file instanceof File ? file.size : 12_480
    const created: KnowledgeDoc = {
      id: Date.now(),
      fileName,
      chunkCount: Math.max(4, Math.round(fileSize / 1800)),
      fileSize,
      createTime: formatDateTime(nowMs()),
    }
    demoKnowledgeDocs = [created, ...demoKnowledgeDocs]
    return created
  }

  if (method === 'DELETE' && path.startsWith('/knowledge/docs/')) {
    const id = Number(path.split('/').pop())
    demoKnowledgeDocs = demoKnowledgeDocs.filter((d) => d.id !== id)
    return null
  }

  // 6. 语音试听
  if (method === 'GET' && path === '/bot/voice/preview/options') {
    const opts: VoiceOptions = {
      available: true,
      provider: 'GPT-SoVITS (Demo)',
      character: 'AnnoDemo Voice',
      mediaType: 'wav',
      maxChars: 80,
      translateEnabled: true,
      baseUrl: 'http://demo-tts.internal:9880',
      emotions: [
        { key: 'warm', label: '温柔日常' },
        { key: 'joy', label: '开心明快' },
        { key: 'calm', label: '沉稳解说' },
        { key: 'sad', label: '轻声低落' },
      ],
    }
    return opts
  }

  if (method === 'POST' && path === '/bot/voice/preview') {
    await sleep(420)
    const req = (body ?? {}) as unknown as VoicePreviewRequest
    const noteMap: Record<string, number[]> = {
      warm: [523.25, 659.25, 783.99, 659.25],
      joy: [587.33, 739.99, 880.0, 1174.66],
      calm: [440.0, 523.25, 659.25, 523.25],
      sad: [493.88, 440.0, 392.0, 329.63],
    }
    const notes = noteMap[req.emotion ?? 'warm'] ?? noteMap.warm
    const wavBytes = buildDemoChimeWav(notes)
    const res: VoicePreview = {
      audioBase64: bytesToBase64(wavBytes),
      mimeType: 'audio/wav',
      byteSize: wavBytes.byteLength,
      provider: 'GPT-SoVITS (Demo 合成示例)',
      character: 'AnnoDemo Voice',
      emotion: req.emotion ?? 'warm',
      lang: /[ぁ-んァ-ン]/.test(req.text ?? '') ? 'ja' : 'zh',
      latencyMs: 420,
      truncated: (req.text?.length ?? 0) > 80,
      cleanedNote: '演示模式使用浏览器端合成示例音效，本地部署后将接入真实 GPT-SoVITS 音色克隆。',
    }
    return res
  }

  // 7. 生图画廊
  if (method === 'GET' && path === '/bot/images') {
    const overview: ImageGalleryOverview = {
      enabled: true,
      ready: true,
      provider: 'local',
      storeDir: '/opt/anno-soft/data/images（示例目录）',
      dailyLimitPerGroup: 12,
      items: demoArtList.map((a) => a.item),
    }
    return overview
  }

  if (method === 'POST' && path === '/bot/images/preview') {
    await sleep(550)
    const prompt = String(body?.prompt ?? '星野极光下的霓虹舞台').trim()
    const palettes: [string, string, string][] = [
      ['#ff4d6d', '#ff8fab', '#6ec6e8'],
      ['#6366f1', '#38bdf8', '#c084fc'],
      ['#10b981', '#34d399', '#38bdf8'],
      ['#f59e0b', '#fb7185', '#a855f7'],
    ]
    const palette = palettes[prompt.length % palettes.length]
    const fileName = `demo-gen-${Date.now().toString().slice(-4)}.svg`
    const svg = buildDemoArtSvg(prompt, 'realtime demo preview', palette)
    const newSpec: DemoArtSpec = {
      item: {
        fileName,
        sizeBytes: svg.length * 42,
        createdAt: nowMs(),
        prompt,
        url: `/api/bot/images/file/${fileName}`,
      },
      title: prompt,
      subtitle: 'realtime demo preview',
      palette,
    }
    demoArtList.unshift(newSpec)
    const res: ImagePreviewResult = {
      mode: 'bytes',
      fileName,
      dataUrl: svgToDataUrl(svg),
      url: newSpec.item.url,
      prompt,
      provider: 'demo-vector',
      latencyMs: 550,
    }
    return res
  }

  // 8. AI 点唱台
  if (method === 'GET' && path === '/bot/sing/options') {
    const opts: SingOptions = {
      enabled: true,
      configured: true,
      online: true,
      busy: false,
      freeVramMb: 18_420,
      gpu: 'Demo Virtual GPU 24GB',
      voices: ['starlight-v1', 'aurora-v2', 'velvet-v1'],
      voiceId: 'starlight-v1',
      clipDurationSeconds: 50,
      diffusionSteps: 45,
      dailyLimitPerGroup: 8,
    }
    return opts
  }

  if (method === 'GET' && path === '/bot/sing/search') {
    const q = String(params.q ?? '').trim().toLowerCase()
    const filtered = q
      ? DEMO_SONGS.filter((s) => s.title.toLowerCase().includes(q) || s.artist.toLowerCase().includes(q))
      : DEMO_SONGS
    const res: SingSearchResult = {
      query: String(params.q ?? ''),
      songs: filtered.length ? filtered : DEMO_SONGS,
    }
    return res
  }

  if (method === 'GET' && path === '/bot/sing/history') {
    const res: SingHistory = { items: [...demoSingHistory] }
    return res
  }

  if (method === 'POST' && path === '/bot/sing/generate') {
    await sleep(680)
    const req = (body ?? {}) as unknown as SingGenerateRequest
    const song = DEMO_SONGS.find((s) => s.id === req.songId) ?? DEMO_SONGS[0]
    const item: SingCoverItem = {
      fileName: `demo-cover-${Date.now().toString().slice(-4)}.wav`,
      url: `/api/bot/sing/file/demo-cover-${Date.now().toString().slice(-4)}.wav`,
      title: req.title || song.title,
      artist: req.artist || song.artist,
      songId: req.songId || song.id,
      voiceId: req.voiceId || 'starlight-v1',
      startSec: req.startSec ?? 45,
      durationSec: req.durationSec ?? 50,
      diffusionSteps: req.diffusionSteps ?? 45,
      sizeBytes: 368_900,
      elapsedMs: 680,
      createdAt: nowMs(),
    }
    demoSingHistory = [item, ...demoSingHistory]
    return item
  }

  // 9. 实时群聊与决策追踪
  if (method === 'GET' && path === '/bot/live/groups') {
    const groups: LiveGroup[] = demoGroupProfiles.map((g) => {
      const msgs = liveState.messagesByChat[g.groupId] ?? []
      const last = msgs[msgs.length - 1]
      return {
        groupId: g.groupId,
        groupName: g.groupName,
        presetKey: g.presetKey,
        lastTime: last?.messageTime ?? nowMs() - 600_000,
        messageCount: msgs.length + 120,
        lastPreview: last?.content?.slice(0, 42) ?? '暂无消息',
        lastDirection: last?.direction ?? 'inbound',
        lastStatus: last?.status ?? 'ok',
      }
    })
    return groups
  }

  if (method === 'GET' && path === '/bot/live/messages') {
    const chatId = Number(params.chatId) || 100001
    return [...(liveState.messagesByChat[chatId] ?? [])]
  }

  if (method === 'GET' && path === '/bot/decisions') {
    let list = [...liveState.decisions]
    if (params.groupId) list = list.filter((d) => d.groupId === Number(params.groupId))
    if (params.outcome) list = list.filter((d) => d.outcome === String(params.outcome))
    if (params.source) list = list.filter((d) => d.source === String(params.source))
    return list
  }

  // 10. Bot 沙箱
  if (method === 'GET' && path === '/bot/sandbox/prefill') {
    const gid = Number(params.groupId) || 100001
    const group = demoGroupProfiles.find((g) => g.groupId === gid) ?? demoGroupProfiles[0]
    const prefill: SandboxPrefill = {
      groupId: group.groupId,
      groupName: group.groupName,
      effectivePresetKey: group.presetKey ?? 'tech-mentor',
      profilePresetKey: group.presetKey,
      snapshot: `[示例上下文]\n林小雨：大家最近有试过 Vue 3.5 + Vite 7 吗？\n陈思远：构建速度很快，而且配合虚拟线程后端响应很稳。`,
      memberCount: (DEMO_MEMBERS[group.groupId] ?? []).length,
      groupEnabled: true,
      chatter: true,
      dryRun: group.groupId === 100003,
      voiceAll: false,
      wakeWords: ['anno', '小助手', 'ai'],
      selfId: 800000,
    }
    return prefill
  }

  if (method === 'POST' && path === '/bot/sandbox/simulate') {
    await sleep(480)
    const req = (body ?? {}) as unknown as SandboxRequest
    const msg = String(req.message ?? '').trim()
    const triggered = Boolean(req.simulateAt || /anno|小助手|ai|帮我|请问|怎么/i.test(msg))
    const presetKey = req.presetKey || 'tech-mentor'
    const preset = demoPresets.find((p) => p.presetKey === presetKey) ?? demoPresets[0]
    const wantsVoice = /语音|读一下|念一下/.test(msg)
    const wantsDraw = /画|生图|插画/.test(msg)

    const reply = triggered
      ? `【沙箱演练回复 · ${preset.name}】已收到「${msg.slice(0, 32)}」。在真实部署中，这里会结合群档案、最近上下文与 RAG 知识库实时推理并解析语音/表情/画图指令标记；当前为 GitHub Pages 安全演示模式，不会调用真实协议端。`
      : null

    const res: SandboxResult = {
      time: nowMs(),
      totalLatencyMs: 480,
      triggered,
      triggerSignal: req.simulateAt ? 'AT' : triggered ? 'WAKE_WORD' : 'NONE',
      triggerLabel: req.simulateAt ? '@提及强触发' : triggered ? '关键词 / 意图触发' : '未命中触发条件（静默）',
      triggerDetail: triggered
        ? '通过触发层与安全守卫检查，进入模型推理管线（零外发演练）'
        : '消息未 @ 机器人且未命中唤醒词，按防打扰策略保持静默',
      outcome: triggered ? 'REPLIED' : 'SILENT',
      outcomeLabel: triggered ? '模拟回复成功' : '策略静默',
      rawReply: reply,
      reply,
      markers: triggered
        ? {
            voice: wantsVoice,
            emotion: wantsVoice ? 'warm' : null,
            sticker: msg.length < 18,
            drawPrompt: wantsDraw ? msg : null,
            musicQuery: null,
            singQuery: null,
          }
        : null,
      latencyMs: 442,
      usage: triggered ? { promptTokens: 284, completionTokens: 96, totalTokens: 380, model: 'deepseek-chat (demo)' } : null,
      error: null,
      personaPresetKey: preset.presetKey,
      systemPrompt: req.systemPromptOverride || preset.systemPrompt,
      userPrompt: `[群聊示例 ${req.groupId ?? 100001}] ${req.senderName || 'Demo 访客'}：${msg}`,
    }
    return res
  }

  // 11. 自保雷达
  if (method === 'GET' && path === '/bot/guards/overview') {
    const overview: GuardOverview = {
      generatedAt: nowMs(),
      redisAvailable: true,
      keyPrefix: 'anno:demo:guard:',
      scannedKeys: 46,
      scanCostMs: 3,
      limits: {
        groupEnabled: true,
        repliesPerMinute: 6,
        cooldownSeconds: 8,
        dailyQuota: 180,
        contextWindowMinutes: 15,
        chatterEnabled: true,
        chatterDecisionIntervalSeconds: 45,
        chatterMinHumanMessages: 4,
        chatterMinIntervalSeconds: 180,
        chatterProbability: 0.25,
        proactiveEnabled: true,
        proactiveCheckSeconds: 300,
        proactiveMinIntervalMinutes: 90,
        proactiveProbability: 0.15,
        proactiveQuietHours: '00:00-08:00',
        imagegenEnabled: true,
        imagegenProvider: 'local',
        imagegenDailyLimit: 12,
        musicEnabled: true,
        musicDailyLimit: 15,
        singEnabled: true,
        singDailyLimit: 8,
        voiceEnabled: true,
        voiceProvider: 'GPT-SoVITS',
        privateRateLimitPerMinute: 10,
        wakeWords: ['anno', '小助手', 'ai'],
      },
      groups: [
        {
          groupId: 100001,
          groupName: '前端技术交流群（示例）',
          presetKey: 'tech-mentor',
          hasProfile: true,
          dryRun: false,
          voiceAll: false,
          minuteUsed: 2,
          minuteTtlSeconds: 42,
          cooldownTtlSeconds: 0,
          dailyUsed: 46,
          dailyTtlSeconds: 31_200,
          imagegenUsed: 3,
          imagegenTtlSeconds: 31_200,
          musicUsed: 4,
          musicTtlSeconds: 31_200,
          singUsed: 2,
          singTtlSeconds: 31_200,
          chatterWindowTtlSeconds: 118,
          proactiveIntervalTtlSeconds: 2_400,
        },
        {
          groupId: 100002,
          groupName: 'AI 架构研习社（示例）',
          presetKey: 'warm-assistant',
          hasProfile: true,
          dryRun: false,
          voiceAll: false,
          minuteUsed: 4,
          minuteTtlSeconds: 28,
          cooldownTtlSeconds: 5,
          dailyUsed: 78,
          dailyTtlSeconds: 31_200,
          imagegenUsed: 5,
          imagegenTtlSeconds: 31_200,
          musicUsed: 2,
          musicTtlSeconds: 31_200,
          singUsed: 1,
          singTtlSeconds: 31_200,
          chatterWindowTtlSeconds: 64,
          proactiveIntervalTtlSeconds: 1_850,
        },
        {
          groupId: 100003,
          groupName: '周末开源茶话会（示例）',
          presetKey: 'concise-ops',
          hasProfile: true,
          dryRun: true,
          voiceAll: false,
          minuteUsed: 1,
          minuteTtlSeconds: 53,
          cooldownTtlSeconds: 0,
          dailyUsed: 19,
          dailyTtlSeconds: 31_200,
          imagegenUsed: 1,
          imagegenTtlSeconds: 31_200,
          musicUsed: 6,
          musicTtlSeconds: 31_200,
          singUsed: 3,
          singTtlSeconds: 31_200,
          chatterWindowTtlSeconds: 150,
          proactiveIntervalTtlSeconds: 3_600,
        },
      ],
      privates: [
        { userIdMasked: '800***01', minuteUsed: 2, minuteTtlSeconds: 38 },
        { userIdMasked: '800***04', minuteUsed: 1, minuteTtlSeconds: 51 },
      ],
    }
    return overview
  }

  // 12. 消息审计
  if (method === 'GET' && path === '/bot/messages') {
    const page = Math.max(1, Number(params.page) || 1)
    const size = Math.max(1, Number(params.size) || 20)
    const kw = String(params.keyword ?? '').trim().toLowerCase()
    let rows = [...demoMessageLogs]
    if (params.sessionType) rows = rows.filter((r) => r.sessionType === params.sessionType)
    if (params.direction) rows = rows.filter((r) => r.direction === params.direction)
    if (params.status) rows = rows.filter((r) => r.status === params.status)
    if (params.hasImageDesc === true || params.hasImageDesc === 'true') rows = rows.filter((r) => !!r.imageDesc)
    if (kw) {
      rows = rows.filter(
        (r) =>
          (r.content ?? '').toLowerCase().includes(kw) ||
          (r.senderNickname ?? '').toLowerCase().includes(kw) ||
          r.chatIdMasked.includes(kw),
      )
    }
    const start = (page - 1) * size
    const res: PageResult<BotMessageLog> = {
      total: rows.length,
      page,
      size,
      records: rows.slice(start, start + size),
    }
    return res
  }

  // 13. 表情包库
  if (method === 'GET' && path === '/bot/stickers') {
    const page = Math.max(1, Number(params.page) || 1)
    const size = Math.max(1, Number(params.size) || 24)
    const start = (page - 1) * size
    return {
      total: demoStickers.length,
      items: demoStickers.slice(start, start + size).map((s) => s.sticker),
    }
  }

  if (method === 'DELETE' && path === '/bot/stickers') {
    const ids = String(params.ids ?? '').split(',').map(Number).filter(Boolean)
    const before = demoStickers.length
    demoStickers = demoStickers.filter((s) => !ids.includes(s.sticker.id))
    return before - demoStickers.length
  }

  if (method === 'DELETE' && /^\/bot\/stickers\/\d+$/.test(path)) {
    const id = Number(path.split('/').pop())
    demoStickers = demoStickers.filter((s) => s.sticker.id !== id)
    return null
  }

  // 14. 人格预设
  if (method === 'GET' && path === '/bot/presets') {
    return [...demoPresets]
  }

  if (method === 'POST' && path === '/bot/presets') {
    const payload = (body ?? {}) as unknown as PresetSave
    const created: BotPreset = {
      id: Date.now(),
      presetKey: payload.presetKey || `demo-preset-${Date.now().toString().slice(-3)}`,
      name: payload.name || '新建演示人格',
      systemPrompt: payload.systemPrompt || '',
      enabled: payload.enabled ?? true,
      updateTime: formatDateTime(nowMs()),
    }
    demoPresets = [created, ...demoPresets]
    return created
  }

  if (method === 'PUT' && /^\/bot\/presets\/\d+$/.test(path)) {
    const id = Number(path.split('/').pop())
    const payload = (body ?? {}) as unknown as PresetSave
    demoPresets = demoPresets.map((p) =>
      p.id === id ? { ...p, ...payload, updateTime: formatDateTime(nowMs()) } : p,
    )
    return demoPresets.find((p) => p.id === id) ?? null
  }

  if (method === 'DELETE' && /^\/bot\/presets\/\d+$/.test(path)) {
    const id = Number(path.split('/').pop())
    demoPresets = demoPresets.filter((p) => p.id !== id)
    return null
  }

  // 15. 群档案与成员
  if (method === 'GET' && path === '/bot/group-profiles') {
    return [...demoGroupProfiles]
  }

  if (method === 'PUT' && /^\/bot\/group-profiles\/\d+$/.test(path)) {
    const gid = Number(path.split('/').pop())
    demoGroupProfiles = demoGroupProfiles.map((g) =>
      g.groupId === gid ? { ...g, ...(body ?? {}), updateTime: formatDateTime(nowMs()) } : g,
    )
    return demoGroupProfiles.find((g) => g.groupId === gid) ?? null
  }

  if (method === 'GET' && /^\/bot\/group-profiles\/\d+\/members$/.test(path)) {
    const gid = Number(path.split('/')[3])
    return [...(DEMO_MEMBERS[gid] ?? [])]
  }

  if (method === 'PUT' && /^\/bot\/group-profiles\/\d+\/members\/\d+$/.test(path)) {
    const parts = path.split('/')
    const gid = Number(parts[3])
    const qq = Number(parts[5])
    const list = DEMO_MEMBERS[gid] ?? []
    const target = list.find((m) => m.memberQq === qq)
    if (target) {
      if (body?.persona !== undefined) target.persona = String(body.persona)
      if (body?.notes !== undefined) target.notes = String(body.notes)
    }
    return null
  }

  // 16. 功能配置
  if (method === 'GET' && path === '/settings/schema') {
    return { domains: structuredClone(demoSettingsDomains) }
  }

  if (method === 'PUT' && /^\/settings\/[^/]+$/.test(path)) {
    const domainKey = path.split('/')[2]
    const values = (body?.values ?? {}) as Record<string, unknown>
    const domain = demoSettingsDomains.find((d) => d.key === domainKey)
    const restartFields: string[] = []
    let hotFields = 0
    if (domain) {
      for (const field of domain.fields) {
        if (field.name in values) {
          if (field.secret && !values[field.name]) continue
          field.value = values[field.name]
          if (field.restart) restartFields.push(field.label)
          else hotFields++
        }
      }
      if (restartFields.length) domain.pendingRestart = true
    }
    const res: SettingsSaveResult = { restartFields, hotFields }
    return res
  }

  if (method === 'POST' && /^\/settings\/[^/]+\/reset$/.test(path)) {
    const domainKey = path.split('/')[2]
    const domain = demoSettingsDomains.find((d) => d.key === domainKey)
    if (domain) {
      domain.fields.forEach((f) => {
        if (!f.secret) f.value = f.defaultValue
      })
      domain.pendingRestart = false
    }
    const res: SettingsSaveResult = { restartFields: [], hotFields: domain?.fields.length ?? 0 }
    return res
  }

  // 17. 在线与限流监控
  if (method === 'GET' && path === '/bot/redis-guards') {
    const res: RedisGuardsResult = {
      redisAvailable: true,
      onlineManageEnabled: true,
      keyPrefix: 'anno:demo:',
      scannedKeys: 46,
      limits: {
        repliesPerMinute: 6,
        cooldownSeconds: 8,
        dailyQuota: 180,
        imagegenDailyLimit: 12,
        musicDailyLimit: 15,
        privateRateLimitPerMinute: 10,
      },
      groups: [
        { groupIdMasked: '100***01', minuteCount: 2, minuteTtlSeconds: 42, cooldownTtlSeconds: 0, dailyQuotaUsed: 46, dailyQuotaTtlSeconds: 31_200, imagegenUsed: 3, musicUsed: 4, chatterWindowTtlSeconds: 118, proactiveCooldownTtlSeconds: 2_400 },
        { groupIdMasked: '100***02', minuteCount: 4, minuteTtlSeconds: 28, cooldownTtlSeconds: 5, dailyQuotaUsed: 78, dailyQuotaTtlSeconds: 31_200, imagegenUsed: 5, musicUsed: 2, chatterWindowTtlSeconds: 64, proactiveCooldownTtlSeconds: 1_850 },
        { groupIdMasked: '100***03', minuteCount: 1, minuteTtlSeconds: 53, cooldownTtlSeconds: 0, dailyQuotaUsed: 19, dailyQuotaTtlSeconds: 31_200, imagegenUsed: 1, musicUsed: 6, chatterWindowTtlSeconds: 150, proactiveCooldownTtlSeconds: 3_600 },
      ],
      privateLimits: [
        { userIdMasked: '800***01', minuteCount: 2, minuteTtlSeconds: 38 },
        { userIdMasked: '800***04', minuteCount: 1, minuteTtlSeconds: 51 },
      ],
    }
    return res
  }

  if (method === 'GET' && path === '/online') {
    return [...demoOnlineSessions]
  }

  if (method === 'DELETE' && path.startsWith('/online/')) {
    const parts = path.split('/').filter(Boolean)
    const userId = Number(parts[1])
    const jti = parts[2]
    demoOnlineSessions = demoOnlineSessions.filter((s) =>
      jti ? !(s.userId === userId && s.jti === jti) : s.userId !== userId,
    )
    return null
  }

  // 18. 系统健康（完全脱敏，不含真实本机路径与 QQ 号）
  if (method === 'GET' && path === '/system/overview') {
    const res: SystemHealthOverview = {
      generatedAt: nowMs(),
      uptimeSeconds: 432_840 + Math.floor((nowMs() / 1000) % 3600),
      overallStatus: 'up',
      overallLabel: '核心服务运行正常（演示模式）',
      services: [
        { key: 'backend', name: 'Spring Boot 4 核心服务', status: 'up', statusLabel: '在线', latencyMs: 4, detail: 'JDK 21 虚拟线程已启用 · 堆内存占用健康', endpoint: 'http://demo-api.internal:8080', critical: true },
        { key: 'mysql', name: 'MySQL 业务存储', status: 'up', statusLabel: '在线', latencyMs: 6, detail: '连接池活跃 3/16 · 审计与配置表就绪', endpoint: 'mysql://demo-db.internal:3306/anno', critical: true },
        { key: 'redis', name: 'Redis 限流与会话缓存', status: 'up', statusLabel: '在线', latencyMs: 2, detail: '滑动窗口计数与在线会话同步正常', endpoint: 'redis://demo-redis.internal:6379', critical: true },
        { key: 'rag', name: 'RAG 向量检索引擎', status: 'up', statusLabel: '在线', latencyMs: 18, detail: `BAAI/bge-m3 就绪 · 已索引 ${demoKnowledgeDocs.length} 份文档`, endpoint: 'local://rag-vector-store', critical: false },
        { key: 'onebot', name: 'OneBot 协议端', status: 'up', statusLabel: '在线', latencyMs: 14, detail: '演示模拟协议通道 · 零真实外联', endpoint: 'http://demo-bot.internal:3000', critical: false },
        { key: 'gptsovits', name: 'GPT-SoVITS 语音合成', status: 'up', statusLabel: '在线', latencyMs: 36, detail: '多情绪 TTS 试听就绪（演示音效模式）', endpoint: 'http://demo-tts.internal:9880', critical: false },
        { key: 'sing', name: 'AI 点唱服务', status: 'up', statusLabel: '在线', latencyMs: 42, detail: '副歌定位与翻唱管线在线 · 显存充裕', endpoint: 'http://demo-sing.internal:9890', critical: false },
      ],
      botLogin: {
        enabled: true,
        reachable: true,
        loggedIn: true,
        userId: 800000000,
        nickname: 'AnnoDemo Bot',
        accountQq: '800***000',
        apiBaseUrl: 'http://demo-bot.internal:3000',
        webuiUrl: null,
        latencyMs: 14,
        message: '在线演示模式：展示健康监控面板交互，不暴露任何个人账号或二维码。',
        qrAvailable: false,
        qrImageDataUrl: null,
        qrUrl: null,
        qrExpiredMessage: null,
        qrExpired: false,
        qrStopped: false,
        qrUpdatedAt: nowMs(),
        logFile: null,
      },
      autostart: {
        enabled: true,
        botEnabled: true,
        botCommand: 'demo-managed-runtime',
        logName: 'anno-demo.log',
        llbotLogFile: '/var/log/anno-soft/demo-bot.log',
        gptsovitsEnabled: true,
        botReadyTimeoutSeconds: 30,
      },
    }
    return res
  }

  return null
}

// -------------------- 演示模式二进制资源与流式模拟 --------------------

export function resolveDemoBlobUrl(path: string): string {
  // 表情包
  const stickerMatch = path.match(/\/bot\/stickers\/(\d+)\/image/)
  if (stickerMatch) {
    const id = Number(stickerMatch[1])
    const found = demoStickers.find((s) => s.sticker.id === id)
    const svg = found
      ? buildDemoStickerSvg(found.emoji, found.caption, found.accent)
      : buildDemoStickerSvg('✨', 'Demo Sticker', '#6ec6e8')
    return svgToBlobUrl(svg)
  }

  // 生图画廊
  const imgMatch = path.match(/\/bot\/images\/file\/(.+)$/)
  if (imgMatch) {
    const fileName = decodeURIComponent(imgMatch[1])
    const found = demoArtList.find((a) => a.item.fileName === fileName)
    const svg = found
      ? buildDemoArtSvg(found.title, found.subtitle, found.palette)
      : buildDemoArtSvg('AnnoSoft Gallery', 'vector demo preview', ['#ff4d6d', '#ff8fab', '#6ec6e8'])
    return svgToBlobUrl(svg)
  }

  // 点唱台音频
  if (path.includes('/bot/sing/')) {
    return buildDemoChimeBlobUrl([523.25, 659.25, 783.99, 880.0, 1046.5, 880.0])
  }

  return svgToBlobUrl(buildDemoStickerSvg('🎛️', 'Demo Asset', '#38bdf8'))
}

/** 模拟 AI 流式聊天（SSE 逐字输出） */
export async function streamDemoChat(
  message: string,
  { model, signal, onToken }: StreamChatOptions,
): Promise<void> {
  const modelName = model || 'deepseek-chat'
  const lower = message.toLowerCase()

  let reply: string
  if (lower.includes('rag') || message.includes('知识库') || message.includes('向量')) {
    reply = `### RAG 检索增强流程（${modelName} · 演示回复）\n\n在 **AnnoSoft** 中，你的文档会经过以下 3 步进入检索链路：\n\n1. **切片与向量化**：使用 \`BAAI/bge-m3\` 对 Markdown / PDF 切块（建议 350~500 字符、15% 重叠）。\n2. **相似度召回**：提问时检索 Top-K 相关片段并过滤低分噪音。\n3. **上下文注入**：把召回片段与系统人格拼装后流式输出。\n\n> 当前处于 GitHub Pages 纯前端演示模式，可在左侧 **「知识库管理」** 体验上传与文档列表管理。`
  } else if (lower.includes('spring') || lower.includes('java') || message.includes('虚拟线程') || message.includes('架构')) {
    reply = `### AnnoSoft 模块化架构概览\n\n- **后端核心**：Java 21 + Spring Boot 4，结合虚拟线程承载高并发 I/O 聚合与 SSE 流式推送。\n- **按开关启停**：Web 鉴权、AI 对话、RAG、QQ 机器人、TTS 语音、生图、点唱全部通过配置开关解耦。\n- **安全治理**：Redis 滑动窗口限流 + 冷却保护 + Dry-Run 沙箱演练，防止群聊刷屏与配额超支。\n\n\`\`\`yaml\nanno:\n  ai.enabled: true\n  rag.enabled: true\n  bot.group-enabled: true\n\`\`\`\n\n你可以切到左侧 **「数据看板」** 亲自点一次虚拟线程 vs 固定线程池的并发对比压测！`
  } else {
    reply = `你好！我是 **AnnoSoft 在线演示助手**（当前模拟模型：\`${modelName}\`）。\n\n你刚刚发送了：**「${message.slice(0, 60)}」**\n\n在这里你可以零配置体验前端控制台的全部核心能力：\n- 📊 **数据看板 & 群聊洞察**：ECharts 多维图表与活跃热力图\n- 🧪 **Bot 沙箱 & 决策追踪**：模拟群聊触发条件、观察五层决策链路\n- 🛡️ **自保雷达 & 功能配置**：查看 Redis 频控仪表盘与热更新表单\n- 🎨 **语音 / 生图 / 点唱工坊**：内置纯前端演示资源，点击即可交互\n\n> 💡 本在线演示的所有数据均为脱敏模拟，完全运行在你的浏览器本地。`
  }

  const chars = Array.from(reply)
  for (let i = 0; i < chars.length; i += 2) {
    if (signal?.aborted) return
    onToken(chars.slice(i, i + 2).join(''))
    await sleep(22)
  }
}

/** 模拟实时群聊 SSE 推送（每 14 秒推送一条脱敏示例对话） */
export function openDemoLiveStream(handlers: BotLiveStreamHandlers): () => void {
  const samplePool = [
    { groupId: 100001, groupName: '前端技术交流群（示例）', senderId: 800002, sender: '陈思远', msg: '小助手，Redis 滑动窗口和固定窗口限流的核心区别是什么？', reply: '滑动窗口能避免跨分钟边界的瞬时双倍流量毛刺，AnnoSoft 自保雷达里按群维度做了分钟窗口 + 冷却秒数双重防护。' },
    { groupId: 100002, groupName: 'AI 架构研习社（示例）', senderId: 800005, sender: '顾星河', msg: '@AnnoDemo SSE 流式回复相比 WebSocket 有什么优势？', reply: '对于单向服务端推送（AI 逐字输出、实时日志流），SSE 基于标准 HTTP、原生支持断点重连且穿透代理更友好。' },
    { groupId: 100003, groupName: '周末开源茶话会（示例）', senderId: 800006, sender: '陆知行', msg: '小助手，巡检一下当前演示环境的服务健康状态', reply: '巡检完成：核心 API、MySQL、Redis、RAG 检索与多模态工坊演示通道均处于绿色在线状态。' },
  ]

  let cursor = 0
  let msgSeq = 6000
  let stopped = false

  const connectTimer = window.setTimeout(() => {
    if (!stopped) handlers.onStatus?.('connected')
  }, 180)

  const interval = window.setInterval(() => {
    if (stopped) return
    const item = samplePool[cursor % samplePool.length]
    cursor++
    const now = nowMs()
    const inId = ++msgSeq
    const outId = ++msgSeq

    const inMsg: LiveMessage = {
      id: inId,
      sessionType: 'group',
      chatId: item.groupId,
      senderId: item.senderId,
      senderNickname: item.sender,
      direction: 'inbound',
      status: 'ok',
      content: item.msg,
      imageDesc: null,
      media: [],
      messageId: 95000 + inId,
      messageTime: now,
      createTime: now,
    }
    liveState.messagesByChat[item.groupId] = [...(liveState.messagesByChat[item.groupId] ?? []), inMsg]
    handlers.onMessage?.(inMsg)

    window.setTimeout(() => {
      if (stopped) return
      const replyTime = nowMs()
      const outMsg: LiveMessage = {
        id: outId,
        sessionType: 'group',
        chatId: item.groupId,
        senderId: 800000,
        senderNickname: 'AnnoDemo Bot',
        direction: 'outbound',
        status: 'ok',
        content: item.reply,
        imageDesc: null,
        media: [],
        messageId: 95000 + outId,
        messageTime: replyTime,
        createTime: replyTime,
      }
      liveState.messagesByChat[item.groupId] = [...(liveState.messagesByChat[item.groupId] ?? []), outMsg]
      handlers.onMessage?.(outMsg)

      const trace: DecisionTrace = {
        id: `trace-live-${outId}`,
        time: replyTime,
        messageLogId: inId,
        source: 'group',
        groupId: item.groupId,
        groupName: item.groupName,
        senderId: item.senderId,
        senderName: item.sender,
        message: item.msg,
        dryRun: false,
        triggerSignal: 'WAKE_WORD',
        triggerLabel: '实时演示触发',
        layers: [
          { key: 'trigger', title: '触发判定', status: 'pass', detail: '命中示例关键词', meta: {} },
          { key: 'guard', title: '自保限流', status: 'pass', detail: '限流与冷却检测通过', meta: {} },
          { key: 'llm', title: '大模型推理', status: 'pass', detail: '演示引擎耗时 920ms', meta: {} },
        ],
        outcome: 'REPLIED',
        outcomeLabel: '已回复',
        haltStage: null,
        reply: item.reply,
        rawReply: item.reply,
        markers: { voice: false, emotion: null, sticker: false, drawPrompt: null, musicQuery: null, singQuery: null },
        latencyMs: 920,
        usage: { promptTokens: 240, completionTokens: 82, totalTokens: 322, model: 'deepseek-chat (demo)' },
        error: null,
      }
      liveState.decisions.unshift(trace)
      handlers.onDecision?.(trace)
    }, 950)
  }, 14_000)

  return () => {
    stopped = true
    clearTimeout(connectTimer)
    clearInterval(interval)
    handlers.onStatus?.('closed')
  }
}

function safeJson(raw: string): Record<string, unknown> | undefined {
  try {
    return JSON.parse(raw)
  } catch {
    return undefined
  }
}
