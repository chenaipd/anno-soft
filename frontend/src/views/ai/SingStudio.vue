<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Headset, Refresh, Search, Timer, VideoPlay } from '@element-plus/icons-vue'
import {
  fetchSingAudioObjectUrl,
  generateSingCover,
  getSingHistory,
  getSingOptions,
  searchSingSongs,
} from '@/api/sing'
import type { SingCoverItem, SingOptions, SingSongItem } from '@/api/sing'

const options = ref<SingOptions | null>(null)
const loadingOptions = ref(true)
const failedOptions = ref(false)

const query = ref('')
const searching = ref(false)
const searched = ref(false)
const songs = ref<SingSongItem[]>([])
const selectedSong = ref<SingSongItem | null>(null)

const voiceId = ref('')
const durationSec = ref(55)
const diffusionSteps = ref(45)
const autoChorus = ref(true)
const startSec = ref(0)

const generating = ref(false)
const activeItem = ref<SingCoverItem | null>(null)
const audioSrc = ref('')
const playing = ref(false)
const currentTime = ref(0)
const duration = ref(0)
const audioEl = ref<HTMLAudioElement | null>(null)
let currentObjectUrl = ''

const history = ref<SingCoverItem[]>([])
const loadingHistory = ref(false)

const serviceState = computed(() => {
  const o = options.value
  if (!o) return { tone: 'muted', text: '读取中' }
  if (!o.enabled) return { tone: 'muted', text: '模块未开启' }
  if (!o.configured) return { tone: 'muted', text: '未配置服务地址' }
  if (!o.online) return { tone: 'danger', text: '台式机离线' }
  if (o.busy) return { tone: 'warn', text: '忙碌中' }
  return { tone: 'ok', text: '台式机在线' }
})

const canGenerate = computed(() => {
  const o = options.value
  return !!o && o.enabled && o.configured && o.online && !o.busy && !!selectedSong.value && !generating.value
})

function formatDurationMs(ms: number): string {
  if (!ms || ms <= 0) return '--:--'
  const total = Math.round(ms / 1000)
  const m = Math.floor(total / 60)
  const s = total % 60
  return `${m}:${String(s).padStart(2, '0')}`
}

function formatClock(sec: number): string {
  if (!Number.isFinite(sec) || sec <= 0) return '0:00'
  const m = Math.floor(sec / 60)
  const s = Math.floor(sec % 60)
  return `${m}:${String(s).padStart(2, '0')}`
}

function formatSize(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(2)} MB`
  return `${(bytes / 1024).toFixed(1)} KB`
}

function formatLatency(ms: number): string {
  if (!ms || ms < 0) return '—'
  return ms >= 1000 ? `${(ms / 1000).toFixed(1)}s` : `${ms}ms`
}

function formatTime(ms: number): string {
  if (!ms) return '—'
  return new Date(ms).toLocaleString('zh-CN', { hour12: false })
}

async function loadOptions() {
  loadingOptions.value = true
  try {
    const data = await getSingOptions()
    const first = !options.value
    options.value = data
    failedOptions.value = false
    if (first) {
      voiceId.value = data.voiceId && data.voices.includes(data.voiceId) ? data.voiceId : (data.voices[0] ?? data.voiceId ?? '')
      durationSec.value = data.clipDurationSeconds
      diffusionSteps.value = data.diffusionSteps
    } else if (!data.voices.includes(voiceId.value)) {
      voiceId.value = data.voices[0] ?? data.voiceId ?? ''
    }
  } catch {
    failedOptions.value = true
  } finally {
    loadingOptions.value = false
  }
}

async function doSearch() {
  const q = query.value.trim()
  if (!q) {
    ElMessage.warning('请输入歌名或歌手')
    return
  }
  if (searching.value) return
  searching.value = true
  searched.value = false
  try {
    const res = await searchSingSongs(q)
    songs.value = res.songs
    selectedSong.value = res.songs[0] ?? null
  } catch {
    songs.value = []
    selectedSong.value = null
  } finally {
    searched.value = true
    searching.value = false
  }
}

function selectSong(song: SingSongItem) {
  selectedSong.value = song
}

async function generate() {
  if (!selectedSong.value || generating.value) return
  const song = selectedSong.value
  generating.value = true
  try {
    const item = await generateSingCover({
      songId: song.id,
      title: song.title,
      artist: song.artist,
      durationMs: song.durationMs,
      voiceId: voiceId.value || null,
      startSec: autoChorus.value ? null : Math.max(0, Math.round((Number(startSec.value) || 0) * 100) / 100),
      durationSec: Number(durationSec.value) || null,
      diffusionSteps: Number(diffusionSteps.value) || null,
    })
    ElMessage.success(`生成成功（耗时 ${formatLatency(item.elapsedMs)}）`)
    await playItem(item, true)
    await Promise.all([loadHistory(), loadOptions()])
  } catch {
    // 请求拦截器已统一提示错误
  } finally {
    generating.value = false
  }
}

async function playItem(item: SingCoverItem, autoplay = false) {
  try {
    const url = await fetchSingAudioObjectUrl(item.url)
    if (currentObjectUrl) URL.revokeObjectURL(currentObjectUrl)
    currentObjectUrl = url
    activeItem.value = item
    audioSrc.value = url
    playing.value = false
    currentTime.value = 0
    duration.value = 0
    await nextTick()
    audioEl.value?.load()
    if (autoplay) {
      audioEl.value?.play().catch(() => {
        // 浏览器可能拦截自动播放，用户点播放按钮即可
      })
    }
  } catch {
    ElMessage.error('音频加载失败，请稍后重试')
  }
}

function togglePlay() {
  const el = audioEl.value
  if (!el || !audioSrc.value) return
  if (el.paused) {
    el.play().catch(() => ElMessage.warning('播放失败，可下载音频本地播放'))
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

async function loadHistory() {
  loadingHistory.value = true
  try {
    const res = await getSingHistory()
    history.value = res.items
  } catch {
    history.value = []
  } finally {
    loadingHistory.value = false
  }
}

function refreshAll() {
  void loadOptions()
  void loadHistory()
}

onMounted(() => {
  void loadOptions()
  void loadHistory()
})

onBeforeUnmount(() => {
  audioEl.value?.pause()
  if (currentObjectUrl) URL.revokeObjectURL(currentObjectUrl)
})
</script>

<template>
  <div class="sing-page">
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">SING STUDIO · AI COVER</p>
        <h1 class="hero-title">点唱台</h1>
        <p class="hero-sub">
          搜索网易云歌曲，调用局域网台式机歌声服务（人声分离 + Seed-VC 零样本歌声转换 + 混音）生成翻唱片段，支持试听、下载与历史回放。
        </p>
      </div>
      <div class="hero-pills">
        <span class="hero-pill" :class="serviceState.tone">{{ serviceState.text }}</span>
        <span class="hero-pill safe">仅生成试听</span>
        <span class="hero-pill safe">不发 QQ 消息</span>
      </div>
    </section>

    <div v-if="loadingOptions && !options" class="glass-card state">正在读取点唱服务状态…</div>
    <div v-else-if="!options" class="glass-card state">
      {{ failedOptions ? '读取点唱配置失败，请确认后端运行中' : '暂无数据' }}
    </div>

    <template v-else>
      <div class="workspace">
        <!-- 左侧：搜索与参数 -->
        <section class="glass-card config-card">
          <div class="card-head">
            <div class="section-title">
              <el-icon><Headset /></el-icon>
              <span>点唱参数</span>
            </div>
            <el-button size="small" text :icon="Refresh" :loading="loadingOptions" @click="refreshAll">
              刷新状态
            </el-button>
          </div>

          <div v-if="!options.enabled" class="warn-banner">
            点唱模块未开启（<code>anno.sing.enabled=false</code>）。
          </div>
          <div v-else-if="!options.configured" class="warn-banner">
            点唱服务未配置：请在「功能配置 → 点唱」填写台式机服务地址与 token（<code>anno.sing.base-url</code>）。
          </div>
          <div v-else-if="!options.online" class="warn-banner">
            台式机歌声服务不可达（未开机 / 服务未起 / 防火墙），仍可搜索歌曲但暂时不能生成。
          </div>
          <div v-else-if="options.busy" class="warn-banner">
            台式机正在为群里点唱，等它唱完再生成。
          </div>

          <div class="config-grid">
            <div class="config-item">
              <span class="config-k">服务状态</span>
              <span class="config-v" :class="serviceState.tone">{{ serviceState.text }}</span>
            </div>
            <div class="config-item">
              <span class="config-k">显卡</span>
              <span class="config-v small">{{ options.gpu || '—' }}</span>
            </div>
            <div class="config-item">
              <span class="config-k">空闲显存</span>
              <span class="config-v">{{ options.freeVramMb != null ? `${options.freeVramMb} MB` : '—' }}</span>
            </div>
            <div class="config-item">
              <span class="config-k">默认参数</span>
              <span class="config-v">{{ options.clipDurationSeconds }}s · {{ options.diffusionSteps }} 步</span>
            </div>
          </div>

          <div class="field">
            <div class="field-row">
              <label class="field-label">搜索歌曲</label>
              <span class="field-hint">网易云音乐 · 输入「歌名 歌手」</span>
            </div>
            <div class="search-row">
              <input
                v-model="query"
                class="text-input"
                placeholder="例如：夜に駆ける YOASOBI"
                maxlength="80"
                @keydown.enter.prevent="doSearch"
              />
              <button type="button" class="search-btn" :disabled="searching" @click="doSearch">
                <el-icon v-if="!searching"><Search /></el-icon>
                <span v-else class="btn-spinner small"></span>
                <span>{{ searching ? '搜索中' : '搜索' }}</span>
              </button>
            </div>
            <div v-if="searched && songs.length === 0 && !searching" class="empty-hint">
              没有找到匹配的歌曲，换个关键词试试
            </div>
            <div v-if="songs.length" class="song-list">
              <button
                v-for="song in songs"
                :key="song.id"
                type="button"
                class="song-item"
                :class="{ active: selectedSong?.id === song.id }"
                @click="selectSong(song)"
              >
                <div class="song-main">
                  <span class="song-title">{{ song.title }}</span>
                  <span class="song-artist">{{ song.artist || '未知歌手' }}</span>
                </div>
                <span class="song-dur">{{ formatDurationMs(song.durationMs) }}</span>
              </button>
            </div>
          </div>

          <div class="field">
            <div class="field-row">
              <label class="field-label">音色</label>
              <span class="field-hint">来自台式机 voices/ 目录</span>
            </div>
            <select v-model="voiceId" class="select-input" :disabled="options.voices.length === 0">
              <option v-for="v in options.voices" :key="v" :value="v">{{ v }}</option>
            </select>
          </div>

          <div class="param-grid">
            <div class="param">
              <label class="field-label">截取时长（秒）</label>
              <input v-model.number="durationSec" type="number" min="5" max="60" class="num-input" />
            </div>
            <div class="param">
              <label class="field-label">扩散步数</label>
              <input v-model.number="diffusionSteps" type="number" min="10" max="50" class="num-input" />
            </div>
            <div class="param">
              <label class="field-label">起点</label>
              <label class="check-label">
                <input v-model="autoChorus" type="checkbox" />
                自动选高潮
              </label>
            </div>
            <div v-if="!autoChorus" class="param">
              <label class="field-label">起点（秒）</label>
              <input v-model.number="startSec" type="number" min="0" step="0.1" class="num-input" />
            </div>
          </div>

          <button type="button" class="run-btn" :disabled="!canGenerate" @click="generate">
            <el-icon v-if="!generating"><VideoPlay /></el-icon>
            <span v-else class="btn-spinner"></span>
            <span>{{ generating ? '台式机正在唱…（首次约 1~3 分钟）' : '生成翻唱' }}</span>
            <span v-if="selectedSong && !generating" class="shortcut">{{ selectedSong.title }}</span>
          </button>
        </section>

        <!-- 右侧：结果 -->
        <section class="glass-card result-card">
          <div class="card-head">
            <div class="section-title">
              <el-icon><Headset /></el-icon>
              <span>试听结果</span>
            </div>
            <span v-if="activeItem" class="result-latency">
              起点 {{ activeItem.startSec }}s · 时长 {{ activeItem.durationSec }}s · 耗时 {{ formatLatency(activeItem.elapsedMs) }}
            </span>
          </div>

          <div v-if="generating" class="result-loading">
            <div class="sound-wave">
              <i v-for="n in 7" :key="n" :style="{ animationDelay: `${n * 0.08}s` }"></i>
            </div>
            <p class="loading-title">台式机正在生成翻唱…</p>
            <p class="loading-sub">
              流程：能量扫描选高潮段 → 下载原曲 → 人声分离 → Seed-VC 转换 → 混音；首次包含模型加载约 1~3 分钟
            </p>
          </div>

          <div v-else-if="!activeItem" class="result-empty">
            <el-icon class="empty-icon"><Headset /></el-icon>
            <p class="empty-title">等待点唱</p>
            <p class="empty-sub">
              搜索并选择一首歌，点击「生成翻唱」，这里会显示音频播放器与生成参数；成品同时写入下方历史作品。
            </p>
            <div class="flow-chips">
              <span>搜歌</span>
              <i>→</i>
              <span>选高潮</span>
              <i>→</i>
              <span>人声分离</span>
              <i>→</i>
              <span>歌声转换</span>
              <i>→</i>
              <span>混音</span>
            </div>
          </div>

          <div v-else class="result-body">
            <div class="result-header">
              <div class="result-badge">
                <span class="badge-dot"></span>
                <div>
                  <div class="badge-title">{{ activeItem.title || '未知歌曲' }}</div>
                  <div class="badge-sub">{{ activeItem.artist || '未知歌手' }} · 音色 {{ activeItem.voiceId }}</div>
                </div>
              </div>
              <div class="result-metrics">
                <span class="metric-pill">起点 <b>{{ activeItem.startSec }}s</b></span>
                <span class="metric-pill">时长 <b>{{ activeItem.durationSec }}s</b></span>
                <span class="metric-pill">步数 <b>{{ activeItem.diffusionSteps }}</b></span>
                <span class="metric-pill">大小 <b>{{ formatSize(activeItem.sizeBytes) }}</b></span>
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
                  <i
                    v-for="n in 32"
                    :key="n"
                    :style="{ height: `${18 + ((n * 37) % 62)}%`, animationDelay: `${(n % 8) * 0.07}s` }"
                  ></i>
                </div>
                <div class="player-foot">
                  <span>{{ formatClock(currentTime) }} / {{ formatClock(duration) }}</span>
                  <a v-if="audioSrc" class="download-link" :href="audioSrc" :download="activeItem.fileName">
                    下载音频
                  </a>
                </div>
              </div>
            </div>

            <div class="safety-note">
              本页仅在后台调用台式机歌声服务并落盘历史，不发送 QQ 消息、不消耗群聊点唱额度；bot 群聊点唱会按群每日上限计数并共用同一歌声服务。
            </div>
          </div>
        </section>
      </div>

      <section class="glass-card history-card">
        <div class="card-head">
          <div class="section-title">
            <el-icon><Timer /></el-icon>
            <span>历史作品</span>
          </div>
          <el-button size="small" text :icon="Refresh" :loading="loadingHistory" @click="loadHistory">
            刷新历史
          </el-button>
        </div>
        <div v-if="history.length === 0" class="empty-hint">
          {{ loadingHistory ? '正在加载历史作品…' : '还没有生成过翻唱' }}
        </div>
        <div v-else class="history-grid">
          <button
            v-for="item in history"
            :key="item.fileName"
            type="button"
            class="history-item"
            :class="{ active: activeItem?.fileName === item.fileName }"
            @click="playItem(item, true)"
          >
            <span class="history-play"><el-icon><VideoPlay /></el-icon></span>
            <span class="history-main">
              <span class="history-title">{{ item.title || '未知歌曲' }}</span>
              <span class="history-sub">{{ item.artist || '未知歌手' }} · {{ item.voiceId }} · {{ item.durationSec }}s</span>
              <span class="history-time">{{ formatTime(item.createdAt) }}</span>
            </span>
          </button>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.sing-page {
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

.hero-pill.safe,
.hero-pill.ok {
  color: #86efac;
  border-color: rgba(74, 222, 128, 0.26);
  background: rgba(74, 222, 128, 0.08);
}

.hero-pill.warn {
  color: #fde68a;
  border-color: rgba(251, 191, 36, 0.28);
  background: rgba(251, 191, 36, 0.08);
}

.hero-pill.danger {
  color: #fca5a5;
  border-color: rgba(248, 113, 113, 0.28);
  background: rgba(248, 113, 113, 0.08);
}

.workspace {
  display: grid;
  grid-template-columns: minmax(380px, 480px) minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.config-card,
.result-card,
.history-card {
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

.config-v.ok {
  color: #86efac;
}

.config-v.warn {
  color: #fde68a;
}

.config-v.danger {
  color: #fca5a5;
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

.text-input,
.select-input,
.num-input {
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.09);
  background: rgba(10, 10, 22, 0.62);
  color: #e9e9f3;
  font-family: inherit;
  font-size: 13px;
  outline: none;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.text-input {
  flex: 1;
  min-width: 0;
  height: 38px;
  padding: 0 12px;
}

.select-input {
  width: 100%;
  height: 34px;
  padding: 0 10px;
  font-size: 12px;
}

.num-input {
  width: 100%;
  height: 34px;
  padding: 0 10px;
  font-size: 12px;
}

.text-input:focus,
.select-input:focus,
.num-input:focus {
  border-color: rgba(255, 77, 109, 0.45);
  box-shadow: 0 0 0 3px rgba(255, 77, 109, 0.08);
}

.text-input::placeholder {
  color: #565670;
}

.select-input:disabled {
  opacity: 0.5;
}

.search-row {
  display: flex;
  gap: 8px;
}

.search-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 14px;
  border-radius: 10px;
  border: 1px solid rgba(255, 77, 109, 0.35);
  background: rgba(255, 77, 109, 0.12);
  color: #fda4af;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  transition: background 0.18s ease, opacity 0.18s ease;
  flex-shrink: 0;
}

.search-btn:hover:not(:disabled) {
  background: rgba(255, 77, 109, 0.2);
}

.search-btn:disabled {
  opacity: 0.6;
  cursor: default;
}

.empty-hint {
  font-size: 12px;
  color: #7c7c96;
  padding: 6px 2px;
}

.song-list {
  display: flex;
  flex-direction: column;
  gap: 5px;
  max-height: 232px;
  overflow-y: auto;
  padding-right: 2px;
}

.song-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  width: 100%;
  padding: 8px 10px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.025);
  color: #d4d4e3;
  text-align: left;
  cursor: pointer;
  transition: all 0.16s ease;
}

.song-item:hover {
  border-color: rgba(255, 77, 109, 0.32);
  background: rgba(255, 77, 109, 0.06);
}

.song-item.active {
  border-color: rgba(255, 77, 109, 0.55);
  background: rgba(255, 77, 109, 0.12);
}

.song-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.song-title {
  font-size: 12.5px;
  font-weight: 600;
  color: #f0f0f8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.song-artist {
  font-size: 11px;
  color: #8e8ea8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.song-dur {
  font-size: 11px;
  color: #7c7c96;
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.param-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.param {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.check-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  font-size: 12px;
  color: #d4d4e3;
  cursor: pointer;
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
  opacity: 0.55;
  cursor: default;
}

.shortcut {
  font-size: 10px;
  font-weight: 400;
  opacity: 0.75;
  margin-left: 4px;
  max-width: 140px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.btn-spinner {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, 0.4);
  border-top-color: #fff;
  animation: spin 0.8s linear infinite;
}

.btn-spinner.small {
  width: 12px;
  height: 12px;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

/* ---------- 结果区 ---------- */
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
  max-width: 460px;
  line-height: 1.65;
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

.safety-note {
  font-size: 11px;
  color: #6b6b85;
  padding-top: 10px;
  border-top: 1px dashed rgba(255, 255, 255, 0.07);
  line-height: 1.6;
}

/* ---------- 历史 ---------- */
.history-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 10px;
}

.history-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.025);
  text-align: left;
  cursor: pointer;
  transition: all 0.16s ease;
  color: inherit;
}

.history-item:hover {
  border-color: rgba(255, 77, 109, 0.32);
  background: rgba(255, 77, 109, 0.06);
}

.history-item.active {
  border-color: rgba(255, 77, 109, 0.55);
  background: rgba(255, 77, 109, 0.1);
}

.history-play {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: rgba(255, 77, 109, 0.16);
  border: 1px solid rgba(255, 77, 109, 0.35);
  color: #fda4af;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.history-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.history-title {
  font-size: 12.5px;
  font-weight: 600;
  color: #f0f0f8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.history-sub {
  font-size: 11px;
  color: #8e8ea8;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.history-time {
  font-size: 10.5px;
  color: #6b6b85;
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
