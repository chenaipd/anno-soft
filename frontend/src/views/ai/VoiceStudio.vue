<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Headset, Microphone, Refresh, VideoPlay } from '@element-plus/icons-vue'
import { getVoiceOptions, previewVoice } from '@/api/voice'
import type { VoiceOptions, VoicePreview } from '@/api/voice'

const SAMPLES = [
  { label: '日语 · 日常', text: 'こんばんは、今日はいい天気ですね。一緒に散歩しませんか？', emotion: 'warm' },
  { label: '日语 · 开心', text: 'やった！うまくいったね、本当に良かった！', emotion: 'joy' },
  { label: '日语 · 低落', text: 'ごめんね、今日はちょっと元気が出なくて……また明日話そう。', emotion: 'sad' },
]

const options = ref<VoiceOptions | null>(null)
const loadingOptions = ref(true)
const failed = ref(false)
const text = ref('こんばんは、今日はいい天気ですね。一緒に散歩しませんか？')
const emotion = ref('warm')
const synthesizing = ref(false)
const result = ref<VoicePreview | null>(null)
const audioSrc = ref('')
const playing = ref(false)
const currentTime = ref(0)
const duration = ref(0)
const audioEl = ref<HTMLAudioElement | null>(null)

const maxChars = computed(() => options.value?.maxChars ?? 60)
const charCount = computed(() => text.value.trim().length)
const willTruncate = computed(() => charCount.value > maxChars.value)
const emotions = computed(() => options.value?.emotions ?? [])
const routeText = '当前语音由本机 GPT-SoVITS 合成：按文本语言判定 zh/ja 作为 text_lang，情绪参考来自角色分享包；合成失败自动降级文字'

const providerLabel = computed(() => (result.value ? 'GPT-SoVITS 克隆音色' : ''))

function formatSize(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(2)} MB`
  return `${(bytes / 1024).toFixed(1)} KB`
}

function formatClock(sec: number): string {
  if (!Number.isFinite(sec) || sec <= 0) return '0:00'
  const m = Math.floor(sec / 60)
  const s = Math.floor(sec % 60)
  return `${m}:${String(s).padStart(2, '0')}`
}

function applySample(sample: (typeof SAMPLES)[number]) {
  text.value = sample.text
  if (sample.emotion && emotions.value.some((e) => e.key === sample.emotion)) {
    emotion.value = sample.emotion
  } else if (!sample.emotion) {
    emotion.value = ''
  }
}

async function loadOptions() {
  loadingOptions.value = true
  try {
    options.value = await getVoiceOptions()
    failed.value = false
  } catch {
    failed.value = true
  } finally {
    loadingOptions.value = false
  }
}

async function synthesize() {
  if (synthesizing.value) return
  if (!text.value.trim()) {
    ElMessage.warning('请输入要试听的文本')
    return
  }
  synthesizing.value = true
  try {
    const res = await previewVoice({ text: text.value, emotion: emotion.value || null })
    result.value = res
    audioSrc.value = `data:${res.mimeType};base64,${res.audioBase64}`
    playing.value = false
    currentTime.value = 0
    duration.value = 0
    await nextTick()
    audioEl.value?.load()
    audioEl.value?.play().catch(() => {
      // 浏览器可能拦截自动播放，用户点播放按钮即可
    })
  } finally {
    synthesizing.value = false
  }
}

function togglePlay() {
  const el = audioEl.value
  if (!el || !audioSrc.value) return
  if (el.paused) {
    el.play().catch(() => ElMessage.warning('播放失败，可尝试下载音频'))
  } else {
    el.pause()
  }
}

function onTimeUpdate() {
  currentTime.value = audioEl.value?.currentTime ?? 0
}

function onMetaLoaded() {
  duration.value = audioEl.value?.duration ?? 0
}

onMounted(loadOptions)

onBeforeUnmount(() => {
  audioEl.value?.pause()
})
</script>

<template>
  <div class="voice-page">
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">VOICE LAB · TTS PREVIEW</p>
        <h1 class="hero-title">语音试听台</h1>
        <p class="hero-sub">
          输入文本来走一遍生产语音链路：朗读清洗、语言判定、情绪切换与 GPT-SoVITS 克隆音色合成。
        </p>
      </div>
      <div class="hero-pills">
        <span class="hero-pill safe">仅合成音频</span>
        <span class="hero-pill safe">不发 QQ 消息</span>
        <span class="hero-pill safe">不落库</span>
      </div>
    </section>

    <div v-if="loadingOptions && !options" class="glass-card state">正在读取语音配置…</div>
    <div v-else-if="!options" class="glass-card state">
      {{ failed ? '读取语音配置失败，请确认后端运行中' : '暂无数据' }}
    </div>

    <div v-else class="workspace">
      <!-- 左侧：配置与输入 -->
      <section class="glass-card config-card">
        <div class="card-head">
          <div class="section-title">
            <el-icon><Microphone /></el-icon>
            <span>合成参数</span>
          </div>
          <el-button size="small" text :icon="Refresh" :loading="loadingOptions" @click="loadOptions">
            刷新配置
          </el-button>
        </div>

        <div v-if="!options.available" class="warn-banner">
          语音模块未开启（<code>anno.voice.enabled=false</code>）或未装配，无法试听。
        </div>

        <div class="config-grid">
          <div class="config-item">
            <span class="config-k">GPT-SoVITS 角色</span>
            <span class="config-v">{{ options.character || '未配置' }}</span>
          </div>
          <div class="config-item">
            <span class="config-k">SoVITS 服务地址</span>
            <span class="config-v mono small">{{ options.baseUrl }}</span>
          </div>
          <div class="config-item">
            <span class="config-k">音频格式</span>
            <span class="config-v">{{ options.mediaType }}</span>
          </div>
          <div class="config-item">
            <span class="config-k">朗读字数上限</span>
            <span class="config-v">{{ options.maxChars }} 字</span>
          </div>
        </div>

        <p class="route-note">{{ routeText }}</p>

        <div class="field">
          <div class="field-row">
            <label class="field-label">试听文本</label>
            <span class="char-count" :class="{ over: willTruncate }">
              {{ charCount }} / {{ maxChars }} 字{{ willTruncate ? ' · 超出将截断' : '' }}
            </span>
          </div>
          <textarea
            v-model="text"
            class="text-area"
            rows="5"
            maxlength="500"
            placeholder="输入要朗读的文本，例如：こんばんは、今日はいい天気ですね。"
            @keydown.meta.enter.prevent="synthesize"
            @keydown.ctrl.enter.prevent="synthesize"
          ></textarea>
          <div class="sample-row">
            <button
              v-for="sample in SAMPLES"
              :key="sample.label"
              type="button"
              class="sample-chip"
              @click="applySample(sample)"
            >
              {{ sample.label }}
            </button>
          </div>
        </div>

        <div class="field">
          <div class="field-row">
            <label class="field-label">情绪（GPT-SoVITS 参考情绪）</label>
            <span class="field-hint">{{ emotions.length ? `${emotions.length} 种可选` : '当前配置无情绪选项' }}</span>
          </div>
          <select v-model="emotion" class="emotion-select" :disabled="emotions.length === 0">
            <option value="">默认情绪（参考索引 default_emotion）</option>
            <option v-for="item in emotions" :key="item.key" :value="item.key">
              {{ item.label }}（{{ item.key }}）
            </option>
          </select>
          <p v-if="emotions.length === 0" class="field-hint">
            当前未解析到情绪参考音频，请检查 GPT-SoVITS 分享包 pack-root / character 配置。
          </p>
        </div>

        <button
          type="button"
          class="run-btn"
          :disabled="synthesizing || !options.available"
          @click="synthesize"
        >
          <el-icon v-if="!synthesizing"><VideoPlay /></el-icon>
          <span v-else class="btn-spinner"></span>
          <span>{{ synthesizing ? '合成中…（首次可能需预热 10~20 秒）' : '合成试听' }}</span>
          <span class="shortcut">⌘ / Ctrl + Enter</span>
        </button>
      </section>

      <!-- 右侧：结果 -->
      <section class="glass-card result-card">
        <div class="card-head">
          <div class="section-title">
            <el-icon><Headset /></el-icon>
            <span>试听结果</span>
          </div>
          <span v-if="result" class="result-latency">合成耗时 {{ result.latencyMs >= 1000 ? `${(result.latencyMs / 1000).toFixed(2)}s` : `${result.latencyMs}ms` }}</span>
        </div>

        <div v-if="synthesizing" class="result-loading">
          <div class="sound-wave">
            <i v-for="n in 7" :key="n" :style="{ animationDelay: `${n * 0.08}s` }"></i>
          </div>
          <p class="loading-title">正在合成语音…</p>
          <p class="loading-sub">GPT-SoVITS 首个请求包含模型预热约 14 秒；热状态约 5 秒一条</p>
        </div>

        <div v-else-if="!result" class="result-empty">
          <el-icon class="empty-icon"><Headset /></el-icon>
          <p class="empty-title">等待试听</p>
          <p class="empty-sub">
            在左侧输入文本并点击「合成试听」，这里会显示音频播放器、实际路由到的提供方、情绪与合成耗时。
          </p>
          <div class="flow-chips">
            <span>朗读清洗</span>
            <i>→</i>
            <span>语言判定</span>
            <i>→</i>
            <span>提供方路由</span>
            <i>→</i>
            <span>情绪切换</span>
            <i>→</i>
            <span>TTS 合成</span>
          </div>
        </div>

        <div v-else class="result-body">
          <div class="result-header">
            <div class="result-badge">
              <span class="badge-dot"></span>
              <div>
                <div class="badge-title">{{ providerLabel }}</div>
                <div class="badge-sub">
                  {{ result.lang === 'ja' ? '日语' : '中文' }}
                  <template v-if="result.emotion"> · 情绪 {{ result.emotion }}</template>
                  <template v-else> · 默认情绪</template>
                  <template v-if="result.provider === 'gptsovits' && result.character"> · 角色 {{ result.character }}</template>
                </div>
              </div>
            </div>
            <div class="result-metrics">
              <span class="metric-pill">服务 <b>{{ result.provider }}</b></span>
              <span class="metric-pill">大小 <b>{{ formatSize(result.byteSize) }}</b></span>
              <span class="metric-pill">格式 <b>{{ result.mimeType.replace('audio/', '') }}</b></span>
            </div>
          </div>

          <div class="player-card">
            <audio
              ref="audioEl"
              :src="audioSrc"
              preload="auto"
              @play="playing = true"
              @pause="playing = false"
              @ended="playing = false"
              @timeupdate="onTimeUpdate"
              @loadedmetadata="onMetaLoaded"
            ></audio>
            <button type="button" class="play-btn" :class="{ playing }" @click="togglePlay">
              <span v-if="playing" class="pause-icon"><i></i><i></i></span>
              <span v-else class="play-icon"></span>
            </button>
            <div class="player-main">
              <div class="wave-bars" :class="{ playing }">
                <i v-for="n in 32" :key="n" :style="{ height: `${18 + ((n * 37) % 62)}%`, animationDelay: `${(n % 8) * 0.07}s` }"></i>
              </div>
              <div class="player-foot">
                <span>{{ formatClock(currentTime) }} / {{ formatClock(duration) }}</span>
                <a class="download-link" :href="audioSrc" :download="`voice-${result.provider}-${Date.now()}.${result.mimeType === 'audio/mpeg' ? 'mp3' : 'wav'}`">
                  下载音频
                </a>
              </div>
            </div>
          </div>

          <div v-if="result.truncated && result.cleanedNote" class="note-banner warn">
            {{ result.cleanedNote }}
          </div>

          <div class="echo-block">
            <div class="echo-title">试听文本</div>
            <div class="echo-text">{{ text }}</div>
          </div>

          <div class="safety-note">
            本次试听只调用 TTS 合成并返回音频，未发送 QQ 消息、未写入上下文与消息日志。
          </div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.voice-page {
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

.state {
  color: #9a9ab0;
  font-size: 13px;
  text-align: center;
  padding: 44px 16px;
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
    radial-gradient(circle at 10% 20%, rgba(255, 77, 109, 0.15), transparent 46%),
    radial-gradient(circle at 90% 72%, rgba(167, 139, 250, 0.14), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero-glow {
  position: absolute;
  inset: -40% auto auto 34%;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle, rgba(255, 77, 109, 0.12), transparent 65%);
  pointer-events: none;
}

.eyebrow {
  font-size: 10.5px;
  letter-spacing: 2.4px;
  font-weight: 600;
  color: #ff8fa3;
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

.hero-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  flex-shrink: 0;
}

.hero-pill {
  font-size: 11px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.04);
  color: #9a9ab0;
  white-space: nowrap;
}

.hero-pill.safe {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.26);
  background: rgba(74, 222, 128, 0.08);
}

.workspace {
  display: grid;
  grid-template-columns: minmax(380px, 460px) minmax(0, 1fr);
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
  color: #ff8fa3;
}

.result-latency {
  font-size: 11px;
  color: #7c7c96;
}

.warn-banner {
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(251, 191, 36, 0.08);
  border: 1px solid rgba(251, 191, 36, 0.25);
  color: #fde68a;
  font-size: 12px;
  line-height: 1.6;
}

.warn-banner code {
  color: #fcd34d;
  background: rgba(255, 255, 255, 0.06);
  padding: 0 4px;
  border-radius: 4px;
}

.config-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.config-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 8px 10px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.05);
  min-width: 0;
}

.config-k {
  font-size: 10.5px;
  color: #7c7c96;
}

.config-v {
  font-size: 12px;
  color: #e2e2f0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.config-v.small {
  font-size: 11px;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.route-note {
  font-size: 11px;
  color: #8e8ea8;
  line-height: 1.6;
  padding: 8px 10px;
  border-radius: 9px;
  background: rgba(255, 77, 109, 0.055);
  border: 1px solid rgba(255, 77, 109, 0.16);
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
  gap: 8px;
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

.char-count {
  font-size: 11px;
  color: #7c7c96;
  font-variant-numeric: tabular-nums;
}

.char-count.over {
  color: #fbbf24;
}

.text-area {
  width: 100%;
  resize: vertical;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(10, 10, 22, 0.62);
  color: #e9e9f3;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.7;
  padding: 10px 12px;
  outline: none;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.text-area:focus {
  border-color: rgba(255, 77, 109, 0.45);
  box-shadow: 0 0 0 3px rgba(255, 77, 109, 0.08);
}

.text-area::placeholder {
  color: #565670;
}

.sample-row {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.sample-chip {
  font-size: 10.5px;
  padding: 3px 8px;
  border-radius: 999px;
  border: 1px dashed rgba(255, 255, 255, 0.14);
  background: transparent;
  color: #9a9ab0;
  cursor: pointer;
  transition: all 0.18s ease;
}

.sample-chip:hover {
  color: #fda4af;
  border-color: rgba(255, 77, 109, 0.4);
  background: rgba(255, 77, 109, 0.07);
}

.emotion-select {
  width: 100%;
  height: 34px;
  padding: 0 10px;
  border-radius: 9px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(10, 10, 22, 0.62);
  color: #e9e9f3;
  font-size: 12px;
  outline: none;
}

.emotion-select:focus {
  border-color: rgba(255, 77, 109, 0.45);
}

.emotion-select:disabled {
  opacity: 0.5;
}

.run-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 40px;
  border: 0;
  border-radius: 12px;
  background: linear-gradient(135deg, #ff4d6d, #b65cff 60%, #6ec6e8);
  color: #fff;
  font-size: 13.5px;
  font-weight: 600;
  letter-spacing: 0.4px;
  cursor: pointer;
  box-shadow: 0 14px 30px -16px rgba(255, 77, 109, 0.85);
  transition: transform 0.18s ease, box-shadow 0.18s ease, opacity 0.18s ease;
  margin-top: 2px;
}

.run-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 18px 36px -16px rgba(255, 77, 109, 0.95);
}

.run-btn:disabled {
  opacity: 0.65;
  cursor: default;
}

.shortcut {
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

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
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

.sound-wave {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 48px;
  margin-bottom: 10px;
}

.sound-wave i {
  width: 5px;
  height: 100%;
  border-radius: 4px;
  background: linear-gradient(180deg, #ff8fa3, #6ec6e8);
  animation: wave 0.9s ease-in-out infinite;
}

@keyframes wave {
  0%,
  100% {
    transform: scaleY(0.25);
  }
  50% {
    transform: scaleY(1);
  }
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

.flow-chips {
  margin-top: 12px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
  font-size: 11px;
  color: #9a9ab0;
}

.flow-chips span {
  padding: 4px 9px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.03);
}

.flow-chips i {
  font-style: normal;
  color: #4a4a63;
}

.result-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.result-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.result-badge {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-left: 12px;
  border-left: 3px solid #ff4d6d;
}

.badge-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #ff4d6d;
  box-shadow: 0 0 12px rgba(255, 77, 109, 0.9);
  animation: pulse-dot 1.8s ease-in-out infinite;
}

@keyframes pulse-dot {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.45;
  }
}

.badge-title {
  font-size: 17px;
  font-weight: 700;
  color: #f5f5f7;
  line-height: 1.25;
}

.badge-sub {
  font-size: 11.5px;
  color: #8e8ea8;
  margin-top: 2px;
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

.player-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 14px 16px;
  border-radius: 16px;
  background: linear-gradient(135deg, rgba(255, 77, 109, 0.14), rgba(167, 139, 250, 0.1) 55%, rgba(110, 198, 232, 0.1));
  border: 1px solid rgba(255, 77, 109, 0.28);
}

.play-btn {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  border: 0;
  background: linear-gradient(135deg, #ff4d6d, #b65cff);
  color: #fff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
  box-shadow: 0 10px 24px -10px rgba(255, 77, 109, 0.9);
  transition: transform 0.18s ease;
}

.play-btn:hover {
  transform: scale(1.06);
}

.play-icon {
  width: 0;
  height: 0;
  border-top: 8px solid transparent;
  border-bottom: 8px solid transparent;
  border-left: 13px solid #fff;
  margin-left: 3px;
}

.pause-icon {
  display: inline-flex;
  gap: 4px;
}

.pause-icon i {
  width: 4px;
  height: 15px;
  border-radius: 2px;
  background: #fff;
}

.player-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.wave-bars {
  display: flex;
  align-items: center;
  gap: 3px;
  height: 42px;
}

.wave-bars i {
  flex: 1;
  border-radius: 2px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.4), rgba(255, 255, 255, 0.15));
  transform-origin: center;
  transition: background 0.3s ease;
}

.wave-bars.playing i {
  background: linear-gradient(180deg, #ff8fa3, #6ec6e8);
  animation: bar-dance 0.7s ease-in-out infinite;
}

@keyframes bar-dance {
  0%,
  100% {
    transform: scaleY(0.55);
  }
  50% {
    transform: scaleY(1);
  }
}

.player-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11px;
  color: #b6b6cc;
  font-variant-numeric: tabular-nums;
}

.download-link {
  color: #9bd8ef;
  font-size: 11px;
  text-decoration: none;
  padding: 2px 8px;
  border-radius: 6px;
  border: 1px solid rgba(110, 198, 232, 0.3);
  background: rgba(110, 198, 232, 0.08);
}

.download-link:hover {
  background: rgba(110, 198, 232, 0.16);
}

.note-banner {
  padding: 9px 12px;
  border-radius: 10px;
  font-size: 11.5px;
  line-height: 1.6;
}

.note-banner.warn {
  color: #fde68a;
  background: rgba(251, 191, 36, 0.08);
  border: 1px solid rgba(251, 191, 36, 0.24);
}

.echo-block {
  padding: 11px 14px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.07);
}

.echo-title {
  font-size: 10.5px;
  color: #7c7c96;
  margin-bottom: 4px;
}

.echo-text {
  font-size: 13px;
  line-height: 1.7;
  color: #e2e2f0;
  word-break: break-word;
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
