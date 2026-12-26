<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  ChatRound,
  Cpu,
  Lightning,
  MagicStick,
  Refresh,
  VideoPlay,
} from '@element-plus/icons-vue'
import { listGroupProfiles, listPresets } from '@/api/bot'
import type { BotPreset, GroupProfile } from '@/api/bot'
import { getSandboxPrefill, simulateSandbox } from '@/api/sandbox'
import type { SandboxPrefill, SandboxResult } from '@/api/sandbox'

const QUICK_MESSAGES = [
  '在吗？今天有什么新鲜事吗',
  '推荐一首适合晚上听的歌',
  '帮我画一只戴着红围巾的橘猫',
  '你觉得群里的大家今天会聊什么？',
]

const presets = ref<BotPreset[]>([])
const groupProfiles = ref<GroupProfile[]>([])
const prefill = ref<SandboxPrefill | null>(null)
const prefillLoading = ref(false)
const optionsLoading = ref(true)
const simulating = ref(false)
const result = ref<SandboxResult | null>(null)

const form = reactive({
  groupId: null as number | null,
  presetKey: '',
  senderName: '测试群友',
  message: '',
  simulateAt: true,
  context: '',
  overridePrompt: false,
  systemPromptOverride: '',
})

const activePresetKey = computed(
  () => form.presetKey || prefill.value?.effectivePresetKey || '默认',
)

const contextLineCount = computed(() => {
  const text = form.context.trim()
  if (!text) return 0
  return text.split('\n').filter((line) => line.trim()).length
})

const triggerLabel = computed(() => {
  if (!result.value) return ''
  const signal = result.value.triggerSignal
  if (signal === 'NONE') return '未触发'
  return result.value.triggerLabel || signal
})

const resultTokens = computed(() => result.value?.usage?.totalTokens ?? null)

const markerItems = computed(() => {
  const markers = result.value?.markers
  if (!markers) return []
  const items: { key: string; label: string; value: string }[] = []
  if (markers.voice) {
    items.push({ key: 'voice', label: '语音回复', value: markers.emotion ? `情绪 · ${markers.emotion}` : '默认音色' })
  }
  if (markers.sticker) {
    items.push({ key: 'sticker', label: '附带表情', value: '从新鲜表情库随机补发一张' })
  }
  if (markers.drawPrompt) {
    items.push({ key: 'draw', label: 'AI 画图', value: markers.drawPrompt })
  }
  if (markers.musicQuery) {
    items.push({ key: 'music', label: '音乐卡片', value: markers.musicQuery })
  }
  if (markers.singQuery) {
    items.push({ key: 'sing', label: '点唱', value: markers.singQuery })
  }
  return items
})

function outcomeTone(outcome: string | undefined): string {
  switch (outcome) {
    case 'replied':
      return 'ok'
    case 'silent':
      return 'violet'
    case 'error':
      return 'danger'
    case 'ignored':
      return 'muted'
    default:
      return 'cyan'
  }
}

function formatLatency(ms: number): string {
  return ms >= 1000 ? `${(ms / 1000).toFixed(2)}s` : `${ms}ms`
}

function formatClock(ms: number): string {
  return new Date(ms).toLocaleTimeString('zh-CN', { hour12: false })
}

async function loadPrefill(gid: number | null, fillContext = true) {
  prefillLoading.value = true
  try {
    const p = await getSandboxPrefill(gid)
    prefill.value = p
    if (fillContext) {
      form.context = p.snapshot
    }
  } finally {
    prefillLoading.value = false
  }
}

async function onGroupChanged() {
  const raw = form.groupId
  const gid = raw != null && Number(raw) > 0 ? Number(raw) : null
  form.groupId = gid
  await loadPrefill(gid)
  if (form.overridePrompt) {
    form.systemPromptOverride = ''
    fillPromptFromPreset()
  }
}

async function reloadContext() {
  const gid = form.groupId != null && form.groupId > 0 ? form.groupId : null
  await loadPrefill(gid)
  ElMessage.success('已重新带入最新群上下文')
}

function fillPromptFromPreset() {
  const key = activePresetKey.value
  const preset = presets.value.find((p) => p.presetKey === key)
  if (preset) {
    form.systemPromptOverride = preset.systemPrompt
  } else {
    ElMessage.info('没有找到对应预设的提示词，请直接输入临时提示词')
  }
}

watch(
  () => form.overridePrompt,
  (on) => {
    if (on && !form.systemPromptOverride.trim()) {
      fillPromptFromPreset()
    }
  },
)

watch(
  () => form.presetKey,
  () => {
    if (form.overridePrompt) {
      fillPromptFromPreset()
    }
  },
)

async function runSimulate() {
  if (simulating.value) return
  if (!form.message.trim()) {
    ElMessage.warning('请先输入一条模拟消息')
    return
  }
  simulating.value = true
  try {
    const gid = form.groupId != null && form.groupId > 0 ? form.groupId : null
    const res = await simulateSandbox({
      groupId: gid,
      presetKey: form.presetKey || null,
      systemPromptOverride: form.overridePrompt ? form.systemPromptOverride : null,
      senderName: form.senderName.trim() || '测试群友',
      message: form.message,
      simulateAt: form.simulateAt,
      context: form.context,
    })
    result.value = res
  } finally {
    simulating.value = false
  }
}

function useQuickMessage(text: string) {
  form.message = text
}

function clearResult() {
  result.value = null
}

async function copyText(text: string | null | undefined, label: string) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(`已复制${label}`)
  } catch {
    ElMessage.warning('复制失败，请手动选择文本')
  }
}

onMounted(async () => {
  optionsLoading.value = true
  try {
    const [ps, gs] = await Promise.all([listPresets(), listGroupProfiles()])
    presets.value = ps
    groupProfiles.value = gs
  } finally {
    optionsLoading.value = false
  }
  await loadPrefill(null)
})
</script>

<template>
  <div class="sandbox-page">
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">SIMULATION LAB · 只算不发</p>
        <h1 class="hero-title">Bot 沙箱</h1>
        <p class="hero-sub">
          在网页里模拟一条群消息：真实走触发规则、系统提示词拼装与 AI 决策，解析回复标记并展示实际下发的提示词。
          不发送真实消息、不写上下文、不消耗配额。
        </p>
      </div>
      <div class="hero-chips">
        <span class="hero-chip safe">不发送真实消息</span>
        <span class="hero-chip safe">不落库</span>
        <span class="hero-chip safe">不消耗配额</span>
      </div>
    </section>

    <div class="workspace">
      <!-- 左侧配置 -->
      <section class="glass-card config-card">
        <div class="card-head">
          <div class="section-title">
            <el-icon><MagicStick /></el-icon>
            <span>模拟场景</span>
          </div>
          <span class="card-hint">支持真实群档案 / 虚拟群</span>
        </div>

        <div class="field">
          <label class="field-label">关联群档案</label>
          <el-select
            v-model="form.groupId"
            placeholder="虚拟群（不关联任何档案）"
            clearable
            :loading="prefillLoading || optionsLoading"
            class="full-select"
            @change="onGroupChanged"
          >
            <el-option
              v-for="g in groupProfiles"
              :key="g.groupId"
              :label="`${g.groupName || '未命名群'} · ${g.groupId}`"
              :value="g.groupId"
            />
          </el-select>
          <div v-if="prefill" class="context-chips">
            <span class="ctx-chip">生效人格 <b>{{ prefill.effectivePresetKey }}</b></span>
            <span v-if="prefill.groupName" class="ctx-chip">{{ prefill.groupName }}</span>
            <span class="ctx-chip">成员档案 <b>{{ prefill.memberCount }}</b></span>
            <span class="ctx-chip" :class="{ on: prefill.chatter }">闲聊参与 {{ prefill.chatter ? '开' : '关' }}</span>
            <span v-if="prefill.dryRun" class="ctx-chip warn">dry-run 群</span>
            <span v-if="prefill.voiceAll" class="ctx-chip accent">语音全开群</span>
            <span v-if="prefill.wakeWords.length" class="ctx-chip">唤醒词 {{ prefill.wakeWords.join(' / ') }}</span>
          </div>
        </div>

        <div class="field">
          <label class="field-label">人格预设</label>
          <el-select
            v-model="form.presetKey"
            placeholder="自动（群档案覆盖 / 全局默认）"
            clearable
            :loading="optionsLoading"
            class="full-select"
          >
            <el-option
              v-for="p in presets"
              :key="p.presetKey"
              :label="`${p.name}（${p.presetKey}）${p.enabled ? '' : ' · 已停用'}`"
              :value="p.presetKey"
            />
          </el-select>
          <p class="field-hint">
            留空 = 沿用群档案覆盖的 preset_key 或全局默认；当前解析为 <code>{{ activePresetKey }}</code>
          </p>
        </div>

        <div class="field prompt-field">
          <div class="field-row">
            <label class="field-label">临时覆盖系统提示词</label>
            <el-switch v-model="form.overridePrompt" size="small" />
          </div>
          <template v-if="form.overridePrompt">
            <div class="prompt-tools">
              <span class="field-hint">只对本次模拟生效，不会写入数据库</span>
              <button type="button" class="mini-btn" @click="fillPromptFromPreset">载入当前预设提示词</button>
            </div>
            <textarea
              v-model="form.systemPromptOverride"
              class="code-area"
              rows="7"
              placeholder="输入你想试探的系统提示词（人格部分；群档案、成员名册与能力提示仍会自动追加）"
            ></textarea>
          </template>
          <p v-else class="field-hint">
            打开开关可临时改写人格提示词做 A/B 对比，不用先保存到人格预设。
          </p>
        </div>

        <div class="field">
          <div class="field-row">
            <label class="field-label">模拟群聊上下文</label>
            <button type="button" class="mini-btn" :disabled="prefillLoading" @click="reloadContext">
              <el-icon :class="{ spinning: prefillLoading }"><Refresh /></el-icon>
              重新带入
            </button>
          </div>
          <textarea
            v-model="form.context"
            class="code-area context-area"
            rows="6"
            placeholder="群聊上下文（[HH:mm] 昵称: 内容 行格式）；留空表示群里没有其他发言"
          ></textarea>
          <div class="field-row hint-row">
            <span class="field-hint">
              选择真实群后自动带入最近 {{ contextLineCount ? `${contextLineCount} 行` : '0 行' }}上下文快照，可自由修改
            </span>
            <span class="field-hint">提交时会自动追加当前模拟消息</span>
          </div>
        </div>

        <div class="field">
          <div class="field-row">
            <label class="field-label">模拟消息</label>
            <div class="sender-row">
              <span class="sender-label">发送者</span>
              <input v-model="form.senderName" class="text-input" placeholder="测试群友" />
            </div>
          </div>
          <textarea
            v-model="form.message"
            class="code-area message-area"
            rows="4"
            placeholder="输入一条群消息，例如：在吗？今天有什么新鲜事吗"
            @keydown.meta.enter.prevent="runSimulate"
            @keydown.ctrl.enter.prevent="runSimulate"
          ></textarea>
          <div class="quick-row">
            <button
              v-for="q in QUICK_MESSAGES"
              :key="q"
              type="button"
              class="quick-chip"
              @click="useQuickMessage(q)"
            >
              {{ q }}
            </button>
          </div>
          <div class="trigger-row">
            <label class="check-label">
              <el-checkbox v-model="form.simulateAt" />
              <span>模拟 @ 机器人（不勾则按普通群消息走闲聊 / 唤醒词规则判定）</span>
            </label>
          </div>
        </div>

        <div class="submit-row">
          <button type="button" class="run-btn" :disabled="simulating" @click="runSimulate">
            <el-icon v-if="!simulating"><VideoPlay /></el-icon>
            <span v-else class="btn-spinner"></span>
            <span>{{ simulating ? '模型思考中…' : '运行模拟' }}</span>
            <span class="run-shortcut">⌘ / Ctrl + Enter</span>
          </button>
          <button type="button" class="ghost-btn" :disabled="simulating || !result" @click="clearResult">
            清空结果
          </button>
        </div>
      </section>

      <!-- 右侧结果 -->
      <section class="glass-card result-card">
        <div class="card-head">
          <div class="section-title">
            <el-icon><Cpu /></el-icon>
            <span>模拟结果</span>
          </div>
          <span v-if="result" class="card-hint">
            总耗时 {{ formatLatency(result.totalLatencyMs) }} · {{ formatClock(result.time) }}
          </span>
        </div>

        <div v-if="simulating" class="result-loading">
          <div class="orbit">
            <span class="orbit-ring"></span>
            <span class="orbit-ring delay"></span>
            <el-icon class="orbit-core"><Cpu /></el-icon>
          </div>
          <p class="loading-title">模型正在思考…</p>
          <p class="loading-sub">真实调用模型与工具（不发送到 QQ），通常需要 1~10 秒</p>
          <div class="loading-steps">
            <span>触发判定</span>
            <i></i>
            <span>提示词组装</span>
            <i></i>
            <span>AI 哨兵决策</span>
            <i></i>
            <span>标记解析</span>
          </div>
        </div>

        <div v-else-if="!result" class="result-empty">
          <el-icon class="empty-icon"><Cpu /></el-icon>
          <p class="empty-title">等待模拟</p>
          <p class="empty-sub">
            填写左侧场景后点击「运行模拟」，这里会展示触发判定、模型原始输出、回复标记解析与实际下发的提示词。
          </p>
          <div class="empty-flow">
            <span class="flow-node"><i>1</i>触发规则</span>
            <span class="flow-arrow">→</span>
            <span class="flow-node"><i>2</i>AI 哨兵</span>
            <span class="flow-arrow">→</span>
            <span class="flow-node"><i>3</i>标记解析</span>
            <span class="flow-arrow">→</span>
            <span class="flow-node"><i>4</i>提示词回放</span>
          </div>
        </div>

        <div v-else class="result-body">
          <div class="result-header">
            <div class="outcome-block" :class="outcomeTone(result.outcome)">
              <span class="outcome-label">{{ result.outcomeLabel }}</span>
              <span class="outcome-sub">
                {{ result.triggered ? `触发信号：${triggerLabel}` : '未命中触发条件，未进入 AI 决策' }}
              </span>
            </div>
            <div class="result-metrics">
              <span v-if="result.triggered" class="metric-pill">耗时 <b>{{ formatLatency(result.latencyMs) }}</b></span>
              <span v-if="resultTokens != null" class="metric-pill">tokens <b>{{ resultTokens }}</b></span>
              <span class="metric-pill">人格 <b>{{ result.personaPresetKey }}</b></span>
              <span v-if="form.simulateAt" class="metric-pill">模拟 @</span>
              <span class="metric-pill safe">未发送</span>
            </div>
          </div>

          <!-- 触发判定 -->
          <div class="block">
            <h3 class="block-title">
              <el-icon><Lightning /></el-icon>
              <span>触发判定</span>
            </h3>
            <div class="trigger-card" :class="{ blocked: !result.triggered }">
              <div class="trigger-card-head">
                <span class="trigger-signal">{{ triggerLabel }}</span>
                <span class="trigger-detail">{{ result.triggerDetail }}</span>
              </div>
              <p v-if="!result.triggered" class="trigger-note">
                正常链路下这条消息不会调用 AI（零 token）。可勾选「模拟 @ 机器人」或配置唤醒词后再试。
              </p>
            </div>
          </div>

          <!-- 模型输出 -->
          <div v-if="result.triggered" class="block">
            <h3 class="block-title">
              <el-icon><ChatRound /></el-icon>
              <span>模型决策</span>
            </h3>

            <div v-if="result.outcome === 'replied'" class="reply-card">
              <div class="reply-text">{{ result.reply }}</div>
              <div v-if="markerItems.length" class="marker-list">
                <span
                  v-for="item in markerItems"
                  :key="item.key"
                  class="marker-item"
                  :class="item.key"
                >
                  <span class="marker-key">{{ item.label }}</span>
                  <span class="marker-val">{{ item.value }}</span>
                </span>
              </div>
              <div v-else class="no-marker">未触发附加标记（语音 / 表情 / 画图 / 音乐）</div>
            </div>

            <div v-else-if="result.outcome === 'silent'" class="silent-card">
              <div class="silent-title">模型选择沉默</div>
              <div class="silent-detail">
                {{ result.rawReply ? `原始输出：${result.rawReply}` : '模型返回空内容，视为 NO_REPLY' }}
              </div>
              <div v-if="markerItems.length" class="marker-list">
                <span
                  v-for="item in markerItems"
                  :key="item.key"
                  class="marker-item"
                  :class="item.key"
                >
                  <span class="marker-key">{{ item.label }}</span>
                  <span class="marker-val">{{ item.value }}</span>
                </span>
              </div>
            </div>

            <div v-else-if="result.outcome === 'error'" class="error-card">
              <div class="error-title">AI 调用失败</div>
              <div class="error-detail">{{ result.error || '未知错误' }}</div>
            </div>

            <details v-if="result.rawReply" class="raw-box">
              <summary>模型原始输出</summary>
              <pre>{{ result.rawReply }}</pre>
            </details>

            <div v-if="result.usage || result.latencyMs" class="usage-strip">
              <span v-if="result.latencyMs" class="usage-pill">耗时 <b>{{ formatLatency(result.latencyMs) }}</b></span>
              <span v-if="result.usage?.promptTokens != null" class="usage-pill">输入 <b>{{ result.usage.promptTokens }}</b></span>
              <span v-if="result.usage?.completionTokens != null" class="usage-pill">输出 <b>{{ result.usage.completionTokens }}</b></span>
              <span v-if="result.usage?.totalTokens != null" class="usage-pill">合计 <b>{{ result.usage.totalTokens }}</b></span>
              <span v-if="result.usage?.model" class="usage-pill">模型 <b>{{ result.usage.model }}</b></span>
            </div>
          </div>

          <!-- 提示词回放 -->
          <div v-if="result.systemPrompt" class="block">
            <h3 class="block-title">
              <el-icon><MagicStick /></el-icon>
              <span>提示词回放</span>
            </h3>
            <details class="prompt-box">
              <summary>
                <span>系统提示词（实际拼装）</span>
                <span class="prompt-meta">
                  {{ result.systemPrompt.length }} 字符
                  <button type="button" class="copy-btn" @click.stop="copyText(result.systemPrompt, '系统提示词')">复制</button>
                </span>
              </summary>
              <pre>{{ result.systemPrompt }}</pre>
            </details>
            <details v-if="result.userPrompt" class="prompt-box">
              <summary>
                <span>用户消息（实际发送）</span>
                <span class="prompt-meta">
                  {{ result.userPrompt.length }} 字符
                  <button type="button" class="copy-btn" @click.stop="copyText(result.userPrompt, '用户消息')">复制</button>
                </span>
              </summary>
              <pre>{{ result.userPrompt }}</pre>
            </details>
          </div>

          <div class="safety-note">
            本次模拟未发送真实 QQ 消息、未写入群聊上下文、未产生任何配额或冷却计数。
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.sandbox-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1460px;
  margin: 0 auto;
  width: 100%;
}

.glass-card {
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(14px);
}

.hero {
  position: relative;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 24px;
  border-radius: 20px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background:
    radial-gradient(circle at 10% 18%, rgba(110, 198, 232, 0.16), transparent 46%),
    radial-gradient(circle at 90% 72%, rgba(255, 77, 109, 0.14), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero-glow {
  position: absolute;
  inset: -40% auto auto 30%;
  width: 340px;
  height: 340px;
  background: radial-gradient(circle, rgba(110, 198, 232, 0.16), transparent 65%);
  pointer-events: none;
}

.eyebrow {
  font-size: 10.5px;
  letter-spacing: 2.4px;
  font-weight: 600;
  color: #6ec6e8;
  margin-bottom: 6px;
}

.hero-title {
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 0.5px;
  color: #f5f5f7;
  line-height: 1.25;
}

.hero-sub {
  margin-top: 6px;
  font-size: 12.5px;
  color: #9a9ab0;
  line-height: 1.65;
  max-width: 680px;
}

.hero-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  flex-shrink: 0;
}

.hero-chip {
  font-size: 11px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.04);
  color: #9a9ab0;
  white-space: nowrap;
}

.hero-chip.safe {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.26);
  background: rgba(74, 222, 128, 0.08);
}

.workspace {
  display: grid;
  grid-template-columns: minmax(360px, 460px) minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.config-card,
.result-card {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.result-card {
  min-height: 560px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: #f5f5f7;
}

.section-title .el-icon {
  color: #6ec6e8;
}

.card-hint {
  font-size: 11px;
  color: #7c7c96;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.field-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.field-label {
  font-size: 12px;
  font-weight: 600;
  color: #c9c9dd;
}

.field-hint {
  font-size: 11px;
  color: #7c7c96;
  line-height: 1.55;
}

.field-hint code {
  color: #9bd8ef;
  background: rgba(255, 255, 255, 0.06);
  border-radius: 4px;
  padding: 0 4px;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.full-select {
  width: 100%;
}

.full-select :deep(.el-select__wrapper) {
  background: rgba(15, 15, 25, 0.65);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.09) inset;
  min-height: 34px;
  border-radius: 9px;
}

.context-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 2px;
}

.ctx-chip {
  font-size: 10.5px;
  padding: 2px 7px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.07);
  color: #8e8ea8;
}

.ctx-chip b {
  color: #d4d4e3;
  font-weight: 600;
}

.ctx-chip.on {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.25);
  background: rgba(74, 222, 128, 0.07);
}

.ctx-chip.warn {
  color: #fcd34d;
  border-color: rgba(251, 191, 36, 0.25);
  background: rgba(251, 191, 36, 0.07);
}

.ctx-chip.accent {
  color: #9bd8ef;
  border-color: rgba(110, 198, 232, 0.25);
  background: rgba(110, 198, 232, 0.07);
}

.prompt-tools {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.mini-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  border-radius: 7px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.04);
  color: #9a9ab0;
  font-size: 10.5px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.mini-btn:hover:not(:disabled) {
  color: #f5f5f7;
  border-color: rgba(255, 255, 255, 0.2);
}

.mini-btn:disabled {
  opacity: 0.5;
  cursor: default;
}

.spinning {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.code-area {
  width: 100%;
  resize: vertical;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(10, 10, 22, 0.62);
  color: #e9e9f3;
  font-family: ui-monospace, SFMono-Regular, Menlo, 'PingFang SC', monospace;
  font-size: 12px;
  line-height: 1.65;
  padding: 9px 11px;
  outline: none;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.code-area:focus {
  border-color: rgba(110, 198, 232, 0.45);
  box-shadow: 0 0 0 3px rgba(110, 198, 232, 0.08);
}

.code-area::placeholder {
  color: #565670;
}

.message-area {
  font-family: inherit;
  font-size: 13px;
}

.sender-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.sender-label {
  font-size: 11px;
  color: #7c7c96;
}

.text-input {
  width: 120px;
  height: 28px;
  padding: 0 9px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(10, 10, 22, 0.62);
  color: #f5f5f7;
  font-size: 12px;
  outline: none;
}

.text-input:focus {
  border-color: rgba(110, 198, 232, 0.45);
}

.quick-row {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.quick-chip {
  font-size: 10.5px;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px dashed rgba(255, 255, 255, 0.13);
  background: transparent;
  color: #9a9ab0;
  cursor: pointer;
  transition: all 0.18s ease;
}

.quick-chip:hover {
  color: #9bd8ef;
  border-color: rgba(110, 198, 232, 0.4);
  background: rgba(110, 198, 232, 0.07);
}

.trigger-row {
  margin-top: 2px;
}

.check-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: #9a9ab0;
  cursor: pointer;
}

.submit-row {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 2px;
}

.run-btn {
  flex: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 40px;
  border: 0;
  border-radius: 12px;
  background: linear-gradient(135deg, #ff4d6d, #e14a88 55%, #7b8cff);
  color: #fff;
  font-size: 13.5px;
  font-weight: 600;
  letter-spacing: 0.4px;
  cursor: pointer;
  box-shadow: 0 14px 30px -16px rgba(255, 77, 109, 0.85);
  transition: transform 0.18s ease, box-shadow 0.18s ease, opacity 0.18s ease;
}

.run-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 18px 36px -16px rgba(255, 77, 109, 0.95);
}

.run-btn:disabled {
  opacity: 0.7;
  cursor: default;
}

.run-shortcut {
  font-size: 10px;
  font-weight: 400;
  opacity: 0.7;
  margin-left: 4px;
}

.btn-spinner {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, 0.4);
  border-top-color: #fff;
  animation: spin 0.8s linear infinite;
}

.ghost-btn {
  height: 40px;
  padding: 0 14px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.ghost-btn:hover:not(:disabled) {
  color: #f5f5f7;
  border-color: rgba(255, 255, 255, 0.2);
}

.ghost-btn:disabled {
  opacity: 0.4;
  cursor: default;
}

/* ---------- Result ---------- */
.result-loading,
.result-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  text-align: center;
  padding: 48px 16px;
}

.orbit {
  position: relative;
  width: 96px;
  height: 96px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 8px;
}

.orbit-ring {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1px solid rgba(110, 198, 232, 0.25);
  border-top-color: rgba(110, 198, 232, 0.9);
  animation: spin 1.6s linear infinite;
}

.orbit-ring.delay {
  inset: 12px;
  border-color: rgba(255, 77, 109, 0.2);
  border-bottom-color: rgba(255, 77, 109, 0.85);
  animation-duration: 2.2s;
  animation-direction: reverse;
}

.orbit-core {
  font-size: 26px;
  color: #9bd8ef;
  filter: drop-shadow(0 0 12px rgba(110, 198, 232, 0.6));
}

.loading-title {
  font-size: 15px;
  font-weight: 600;
  color: #f5f5f7;
}

.loading-sub {
  font-size: 12px;
  color: #8e8ea8;
}

.loading-steps {
  margin-top: 10px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
  font-size: 10.5px;
  color: #7c7c96;
}

.loading-steps i {
  width: 14px;
  height: 1px;
  background: rgba(255, 255, 255, 0.15);
  display: inline-block;
}

.empty-icon {
  font-size: 44px;
  color: #4a4a63;
  margin-bottom: 6px;
}

.empty-title {
  font-size: 15px;
  font-weight: 600;
  color: #d4d4e3;
}

.empty-sub {
  font-size: 12px;
  color: #7c7c96;
  line-height: 1.75;
  max-width: 420px;
}

.empty-flow {
  margin-top: 14px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
}

.flow-node {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: #9a9ab0;
  padding: 4px 9px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.03);
}

.flow-node i {
  font-style: normal;
  width: 15px;
  height: 15px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 9px;
  font-weight: 600;
  color: #0b0b14;
  background: #6ec6e8;
}

.flow-arrow {
  color: #4a4a63;
  font-size: 11px;
}

.result-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.result-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.outcome-block {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding-left: 12px;
  border-left: 3px solid #6b6b85;
}

.outcome-block.ok {
  border-color: #4ade80;
}
.outcome-block.violet {
  border-color: #a78bfa;
}
.outcome-block.danger {
  border-color: #fb7185;
}
.outcome-block.cyan {
  border-color: #6ec6e8;
}
.outcome-block.muted {
  border-color: #6b6b85;
}

.outcome-label {
  font-size: 20px;
  font-weight: 700;
  color: #f5f5f7;
  line-height: 1.25;
}

.outcome-sub {
  font-size: 11.5px;
  color: #8e8ea8;
}

.result-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.metric-pill {
  font-size: 11px;
  color: #9a9ab0;
  padding: 4px 9px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.035);
}

.metric-pill b {
  color: #e2e2f0;
  font-weight: 600;
}

.metric-pill.safe {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.25);
  background: rgba(74, 222, 128, 0.08);
}

.block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.block-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  font-weight: 600;
  letter-spacing: 0.8px;
  color: #7c7c96;
  text-transform: uppercase;
}

.block-title .el-icon {
  font-size: 13px;
  color: #6ec6e8;
}

.trigger-card {
  padding: 10px 13px;
  border-radius: 11px;
  background: rgba(110, 198, 232, 0.07);
  border: 1px solid rgba(110, 198, 232, 0.22);
}

.trigger-card.blocked {
  background: rgba(255, 255, 255, 0.035);
  border-color: rgba(255, 255, 255, 0.09);
}

.trigger-card-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.trigger-signal {
  font-size: 12px;
  font-weight: 600;
  color: #9bd8ef;
  padding: 1px 7px;
  border-radius: 6px;
  background: rgba(110, 198, 232, 0.12);
}

.trigger-detail {
  font-size: 12.5px;
  color: #d4d4e3;
}

.trigger-note {
  margin-top: 6px;
  font-size: 11.5px;
  color: #8e8ea8;
  line-height: 1.6;
}

.reply-card {
  padding: 13px 16px;
  border-radius: 4px 16px 16px 16px;
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.18), rgba(110, 198, 232, 0.12) 70%, rgba(167, 139, 250, 0.1));
  border: 1px solid rgba(255, 77, 109, 0.32);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.reply-text {
  font-size: 14px;
  line-height: 1.7;
  color: #fff;
  white-space: pre-wrap;
  word-break: break-word;
}

.marker-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.marker-item {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  padding: 3px 8px;
  border-radius: 7px;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.1);
  font-size: 11px;
}

.marker-key {
  color: #9bd8ef;
  font-weight: 600;
}

.marker-item.sticker .marker-key {
  color: #fcd34d;
}
.marker-item.draw .marker-key {
  color: #c4b5fd;
}
.marker-item.music .marker-key {
  color: #fda4af;
}

.marker-val {
  color: #d4d4e3;
  word-break: break-word;
}

.no-marker {
  font-size: 11px;
  color: #7c7c96;
}

.silent-card {
  padding: 12px 14px;
  border-radius: 12px;
  background: rgba(167, 139, 250, 0.08);
  border: 1px solid rgba(167, 139, 250, 0.24);
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.silent-title {
  font-size: 13px;
  font-weight: 600;
  color: #ddd6fe;
}

.silent-detail {
  font-size: 12px;
  color: #b6b6cc;
  line-height: 1.6;
  word-break: break-word;
}

.error-card {
  padding: 12px 14px;
  border-radius: 12px;
  background: rgba(244, 63, 94, 0.1);
  border: 1px solid rgba(244, 63, 94, 0.3);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.error-title {
  font-size: 13px;
  font-weight: 600;
  color: #fecaca;
}

.error-detail {
  font-size: 12px;
  color: #fda4af;
  line-height: 1.6;
  word-break: break-word;
}

.raw-box,
.prompt-box {
  border-radius: 11px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(10, 10, 22, 0.5);
  padding: 9px 12px;
}

.raw-box summary,
.prompt-box summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  cursor: pointer;
  font-size: 12px;
  color: #b6b6cc;
  user-select: none;
}

.prompt-meta {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 10.5px;
  color: #7c7c96;
}

.copy-btn {
  padding: 1px 7px;
  border-radius: 5px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(255, 255, 255, 0.05);
  color: #9a9ab0;
  font-size: 10.5px;
  cursor: pointer;
}

.copy-btn:hover {
  color: #f5f5f7;
}

.raw-box pre,
.prompt-box pre {
  margin-top: 9px;
  max-height: 320px;
  overflow-y: auto;
  font-size: 12px;
  line-height: 1.7;
  color: #d4d4e3;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: ui-monospace, SFMono-Regular, Menlo, 'PingFang SC', monospace;
}

.usage-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.usage-pill {
  font-size: 10.5px;
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.035);
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 7px;
  padding: 3px 8px;
}

.usage-pill b {
  color: #e2e2f0;
  font-weight: 600;
}

.safety-note {
  font-size: 11px;
  color: #6b6b85;
  padding-top: 10px;
  border-top: 1px dashed rgba(255, 255, 255, 0.07);
  line-height: 1.6;
}

@media (max-width: 1080px) {
  .workspace {
    grid-template-columns: 1fr;
  }
  .hero {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
