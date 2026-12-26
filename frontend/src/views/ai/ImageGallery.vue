<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { CircleClose, MagicStick, Picture, Refresh } from '@element-plus/icons-vue'
import {
  fetchBotImageObjectUrl,
  generateImagePreview,
  getImageGallery,
} from '@/api/images'
import type { GalleryImageItem, ImageGalleryOverview, ImagePreviewResult } from '@/api/images'

const overview = ref<ImageGalleryOverview | null>(null)
const loading = ref(true)
const failed = ref(false)
const prompt = ref('')
const generating = ref(false)
const previewResult = ref<ImagePreviewResult | null>(null)
const objectUrls = reactive<Record<string, string>>({})
const imageFailed = reactive<Record<string, boolean>>({})
const activeItem = ref<GalleryImageItem | null>(null)
const activePreview = ref<ImagePreviewResult | null>(null)
let mounted = true

const providerLabel = computed(() => {
  const p = overview.value?.provider
  if (p === 'local') return 'local · 本地占位图（零费用）'
  if (p === 'qwen') return 'qwen · 百炼千问生图（按张计费）'
  return p || '—'
})

const canGenerate = computed(() => !!overview.value?.enabled && !!overview.value?.ready && !generating.value)

function formatTime(ms: number): string {
  if (!ms) return '—'
  return new Date(ms).toLocaleString('zh-CN', { hour12: false })
}

function formatSize(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(2)} MB`
  return `${(bytes / 1024).toFixed(1)} KB`
}

function revokeAll() {
  for (const key of Object.keys(objectUrls)) {
    URL.revokeObjectURL(objectUrls[key])
    delete objectUrls[key]
  }
  for (const key of Object.keys(imageFailed)) {
    delete imageFailed[key]
  }
}

async function loadGallery() {
  loading.value = true
  try {
    const data = await getImageGallery()
    overview.value = data
    failed.value = false
    revokeAll()
    for (const item of data.items) {
      void loadImage(item)
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function loadImage(item: GalleryImageItem) {
  const fileName = item.fileName
  try {
    const url = await fetchBotImageObjectUrl(item.url)
    if (!mounted) {
      URL.revokeObjectURL(url)
      return
    }
    if (objectUrls[fileName]) {
      URL.revokeObjectURL(objectUrls[fileName])
    }
    objectUrls[fileName] = url
    delete imageFailed[fileName]
  } catch {
    imageFailed[fileName] = true
  }
}

async function generate() {
  if (!prompt.value.trim()) {
    ElMessage.warning('请输入画面描述')
    return
  }
  generating.value = true
  try {
    const res = await generateImagePreview(prompt.value.trim())
    previewResult.value = res
    activeItem.value = null
    activePreview.value = res
    ElMessage.success(`生成成功（${res.provider} · ${res.latencyMs}ms）`)
    await loadGallery()
  } finally {
    generating.value = false
  }
}

function openItem(item: GalleryImageItem) {
  activePreview.value = null
  activeItem.value = item
}

function openPreview(res: ImagePreviewResult) {
  previewResult.value = res
  activeItem.value = null
  activePreview.value = res
}

function closeViewer() {
  activeItem.value = null
  activePreview.value = null
}

function onKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape') closeViewer()
}

const viewerImage = computed(() => {
  if (activePreview.value) {
    return activePreview.value.dataUrl || activePreview.value.url || ''
  }
  if (activeItem.value) {
    return objectUrls[activeItem.value.fileName] || ''
  }
  return ''
})

const viewerTitle = computed(() => {
  if (activePreview.value) return `本次试画 · ${activePreview.value.prompt}`
  if (activeItem.value) return activeItem.value.prompt || activeItem.value.fileName
  return ''
})

const viewerMeta = computed(() => {
  if (activePreview.value) {
    return `${activePreview.value.provider} · ${activePreview.value.latencyMs}ms${activePreview.value.fileName ? ` · ${activePreview.value.fileName}` : ''}`
  }
  if (activeItem.value) {
    return `${formatTime(activeItem.value.createdAt)} · ${formatSize(activeItem.value.sizeBytes)} · ${activeItem.value.fileName}`
  }
  return ''
})

onMounted(() => {
  void loadGallery()
  window.addEventListener('keydown', onKeydown)
})

onBeforeUnmount(() => {
  mounted = false
  window.removeEventListener('keydown', onKeydown)
  revokeAll()
})
</script>

<template>
  <div class="gallery-page">
    <section class="hero">
      <div class="hero-glow"></div>
      <div class="hero-main">
        <p class="eyebrow">IMAGE GALLERY · AI DRAW</p>
        <h1 class="hero-title">生图画廊</h1>
        <p class="hero-sub">
          查看落盘的生成图与画面描述；上方可以直接试画一张（当前 provider 的生成结果会写入画廊），群聊中 AI 输出
          <code>[DRAW:描述]</code> 生成的图也会出现在这里。
        </p>
      </div>
      <div class="hero-side">
        <span class="provider-pill" :class="overview?.provider ?? 'local'">
          <i></i>{{ providerLabel }}
        </span>
        <span class="hero-note">{{ overview?.storeDir || 'data/bot-images' }}</span>
      </div>
    </section>

    <section class="glass-card studio-card">
      <div class="studio-head">
        <div class="section-title">
          <el-icon><MagicStick /></el-icon>
          <span>试画一张</span>
        </div>
        <div class="studio-stats">
          <span class="stat-pill">画廊 <b>{{ overview?.items.length ?? 0 }}</b> 张</span>
          <span class="stat-pill">每群日上限 <b>{{ overview?.dailyLimitPerGroup ?? 0 }}</b></span>
          <el-button size="small" :icon="Refresh" :loading="loading" @click="loadGallery">刷新</el-button>
        </div>
      </div>

      <div v-if="overview && !overview.enabled" class="warn-banner">
        生图模块未开启（<code>anno.imagegen.enabled=false</code>），无法试画与查看画廊。
      </div>
      <div v-else-if="overview && !overview.ready" class="warn-banner">
        生图提供方未就绪（provider={{ overview.provider }}），请检查配置或对应 key。
      </div>

      <div class="studio-body">
        <div class="prompt-box">
          <textarea
            v-model="prompt"
            class="prompt-input"
            rows="3"
            maxlength="300"
            placeholder="输入画面描述，例如：一只戴着红围巾的橘猫，坐在窗边看雪，温暖治愈的水彩风"
            @keydown.meta.enter.prevent="generate"
            @keydown.ctrl.enter.prevent="generate"
          ></textarea>
          <div class="prompt-foot">
            <span class="hint">
              {{ overview?.provider === 'qwen' ? '注意：qwen 按张计费，试画会消耗真实额度' : 'local 占位图零费用，适合联调与演示' }}
            </span>
            <button type="button" class="gen-btn" :disabled="!canGenerate" @click="generate">
              <span v-if="generating" class="btn-spinner"></span>
              <span>{{ generating ? '生成中…' : '生成并展示' }}</span>
              <span class="shortcut">⌘ / Ctrl + Enter</span>
            </button>
          </div>
        </div>

        <div v-if="previewResult" class="preview-card" @click="openPreview(previewResult)">
          <div class="preview-thumb">
            <img
              v-if="previewResult.dataUrl || previewResult.url"
              :src="previewResult.dataUrl || previewResult.url || ''"
              alt="生成结果"
            />
            <el-icon v-else><Picture /></el-icon>
          </div>
          <div class="preview-info">
            <div class="preview-title">本次生成</div>
            <div class="preview-prompt">{{ previewResult.prompt }}</div>
            <div class="preview-meta">
              {{ previewResult.provider }} · {{ previewResult.latencyMs }}ms
              <template v-if="previewResult.fileName"> · 已落盘 {{ previewResult.fileName }}</template>
              <template v-if="previewResult.mode === 'url'"> · 直链（24h 失效）</template>
            </div>
            <div class="preview-tip">点击查看大图</div>
          </div>
        </div>
      </div>
    </section>

    <section class="gallery-section">
      <div class="section-head">
        <div class="section-title">
          <el-icon><Picture /></el-icon>
          <span>画廊</span>
          <span class="section-sub">{{ overview?.items.length ?? 0 }} 张作品</span>
        </div>
        <span class="section-note">点击卡片查看大图与 prompt</span>
      </div>

      <div v-if="loading && !overview" class="glass-card state">加载画廊…</div>
      <div v-else-if="!overview" class="glass-card state">
        {{ failed ? '读取画廊失败，请确认后端运行中' : '暂无数据' }}
      </div>
      <div v-else-if="overview.items.length === 0" class="glass-card state empty-rich">
        <el-icon class="state-icon"><Picture /></el-icon>
        <p class="state-title">画廊还是空的</p>
        <p class="state-sub">
          在上方输入画面描述试画一张；或让 bot 在群里输出 <code>[DRAW:描述]</code>，生成图会自动落盘并出现在这里。
        </p>
      </div>

      <div v-else class="image-grid">
        <button
          v-for="item in overview.items"
          :key="item.fileName"
          type="button"
          class="image-card"
          @click="openItem(item)"
        >
          <div class="image-wrap">
            <img
              v-if="objectUrls[item.fileName]"
              :src="objectUrls[item.fileName]"
              :alt="item.prompt || item.fileName"
              class="image-el"
              loading="lazy"
            />
            <div v-else-if="imageFailed[item.fileName]" class="image-fallback">
              <el-icon><Picture /></el-icon>
              <span>图片加载失败</span>
            </div>
            <div v-else class="image-skeleton">
              <span class="sk-circle"></span>
            </div>
            <span class="image-zoom">查看大图</span>
          </div>
          <div class="image-meta">
            <div class="image-prompt">{{ item.prompt || '（无 prompt 记录）' }}</div>
            <div class="image-foot">
              <span>{{ formatTime(item.createdAt) }}</span>
              <span>{{ formatSize(item.sizeBytes) }}</span>
            </div>
          </div>
        </button>
      </div>
    </section>

    <!-- 大图查看 -->
    <div v-if="activeItem || activePreview" class="viewer-mask" @click.self="closeViewer">
      <div class="viewer-card">
        <button type="button" class="viewer-close" @click="closeViewer">
          <el-icon><CircleClose /></el-icon>
        </button>
        <div class="viewer-image-wrap">
          <img v-if="viewerImage" :src="viewerImage" :alt="viewerTitle" class="viewer-image" />
          <div v-else class="viewer-empty">图片不可用</div>
        </div>
        <div class="viewer-info">
          <div class="viewer-prompt">{{ viewerTitle }}</div>
          <div class="viewer-meta">{{ viewerMeta }}</div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.gallery-page {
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

.state.empty-rich {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 52px 16px;
}

.state-icon {
  font-size: 42px;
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
  line-height: 1.7;
  max-width: 430px;
}

.state-sub code {
  color: #9bd8ef;
  background: rgba(255, 255, 255, 0.06);
  padding: 0 4px;
  border-radius: 4px;
}

/* ---------- Hero ---------- */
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
    radial-gradient(circle at 10% 20%, rgba(167, 139, 250, 0.15), transparent 46%),
    radial-gradient(circle at 90% 72%, rgba(251, 191, 36, 0.12), transparent 48%),
    rgba(16, 16, 34, 0.62);
  overflow: hidden;
}

.hero-glow {
  position: absolute;
  inset: -40% auto auto 34%;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle, rgba(167, 139, 250, 0.12), transparent 65%);
  pointer-events: none;
}

.eyebrow {
  font-size: 10.5px;
  letter-spacing: 2.4px;
  font-weight: 600;
  color: #c4b5fd;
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
  max-width: 700px;
}

.hero-sub code {
  color: #c4b5fd;
  background: rgba(255, 255, 255, 0.06);
  padding: 0 4px;
  border-radius: 4px;
}

.hero-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
  flex-shrink: 0;
}

.provider-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 11px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(255, 255, 255, 0.04);
  color: #d4d4e3;
  font-size: 11.5px;
  white-space: nowrap;
}

.provider-pill i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #a78bfa;
  box-shadow: 0 0 8px rgba(167, 139, 250, 0.8);
}

.provider-pill.qwen i {
  background: #6ec6e8;
  box-shadow: 0 0 8px rgba(110, 198, 232, 0.8);
}

.hero-note {
  font-size: 10.5px;
  color: #6b6b85;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

/* ---------- Studio ---------- */
.studio-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.studio-head {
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
  color: #c4b5fd;
}

.section-sub {
  font-size: 11.5px;
  font-weight: 400;
  color: #7c7c96;
}

.section-note {
  font-size: 11px;
  color: #6b6b85;
}

.studio-stats {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.stat-pill {
  font-size: 11px;
  color: #9a9ab0;
  padding: 4px 9px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.07);
  background: rgba(255, 255, 255, 0.03);
}

.stat-pill b {
  color: #e2e2f0;
  font-weight: 600;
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

.studio-body {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(280px, 0.85fr);
  gap: 14px;
  align-items: stretch;
}

.prompt-box {
  display: flex;
  flex-direction: column;
  gap: 9px;
}

.prompt-input {
  width: 100%;
  resize: vertical;
  border-radius: 12px;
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

.prompt-input:focus {
  border-color: rgba(167, 139, 250, 0.5);
  box-shadow: 0 0 0 3px rgba(167, 139, 250, 0.08);
}

.prompt-input::placeholder {
  color: #565670;
}

.prompt-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.hint {
  font-size: 11px;
  color: #7c7c96;
  line-height: 1.5;
}

.gen-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  height: 36px;
  padding: 0 16px;
  border: 0;
  border-radius: 11px;
  background: linear-gradient(135deg, #a78bfa, #6ec6e8);
  color: #fff;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 12px 26px -14px rgba(167, 139, 250, 0.9);
  transition: transform 0.18s ease, box-shadow 0.18s ease, opacity 0.18s ease;
}

.gen-btn:hover:not(:disabled) {
  transform: translateY(-1px);
}

.gen-btn:disabled {
  opacity: 0.55;
  cursor: default;
}

.shortcut {
  font-size: 9.5px;
  font-weight: 400;
  opacity: 0.7;
}

.btn-spinner {
  width: 13px;
  height: 13px;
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

.preview-card {
  display: flex;
  gap: 12px;
  padding: 10px;
  border-radius: 14px;
  border: 1px solid rgba(167, 139, 250, 0.28);
  background: linear-gradient(135deg, rgba(167, 139, 250, 0.09), rgba(110, 198, 232, 0.06));
  cursor: pointer;
  transition: border-color 0.2s ease, transform 0.2s ease;
}

.preview-card:hover {
  border-color: rgba(167, 139, 250, 0.5);
  transform: translateY(-1px);
}

.preview-thumb {
  width: 104px;
  height: 104px;
  border-radius: 10px;
  overflow: hidden;
  background: rgba(0, 0, 0, 0.3);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.preview-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.preview-thumb .el-icon {
  font-size: 28px;
  color: #6b6b85;
}

.preview-info {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
  justify-content: center;
}

.preview-title {
  font-size: 11px;
  color: #c4b5fd;
  font-weight: 600;
  letter-spacing: 0.5px;
}

.preview-prompt {
  font-size: 12.5px;
  color: #f1f1f7;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.preview-meta {
  font-size: 10.5px;
  color: #8e8ea8;
  word-break: break-all;
}

.preview-tip {
  font-size: 10px;
  color: #6ec6e8;
  margin-top: 2px;
}

/* ---------- Gallery grid ---------- */
.gallery-section {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 0 4px;
}

.image-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 14px;
}

.image-card {
  display: flex;
  flex-direction: column;
  border-radius: 15px;
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.03);
  padding: 0;
  text-align: left;
  color: inherit;
  cursor: pointer;
  transition: transform 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.image-card:hover {
  transform: translateY(-3px);
  border-color: rgba(167, 139, 250, 0.4);
  box-shadow: 0 16px 36px -22px rgba(167, 139, 250, 0.8);
}

.image-wrap {
  position: relative;
  aspect-ratio: 1;
  background: rgba(10, 10, 22, 0.5);
  overflow: hidden;
}

.image-el {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.35s ease;
}

.image-card:hover .image-el {
  transform: scale(1.04);
}

.image-fallback,
.image-skeleton {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: #6b6b85;
  font-size: 11px;
}

.image-fallback .el-icon {
  font-size: 28px;
}

.sk-circle {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, 0.12);
  border-top-color: #a78bfa;
  animation: spin 1s linear infinite;
}

.image-zoom {
  position: absolute;
  right: 8px;
  bottom: 8px;
  font-size: 10px;
  color: #fff;
  background: rgba(10, 10, 20, 0.72);
  border: 1px solid rgba(255, 255, 255, 0.14);
  border-radius: 999px;
  padding: 2px 8px;
  opacity: 0;
  transition: opacity 0.2s ease;
  backdrop-filter: blur(6px);
}

.image-card:hover .image-zoom {
  opacity: 1;
}

.image-meta {
  padding: 9px 11px 10px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.image-prompt {
  font-size: 12px;
  color: #e2e2f0;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 36px;
}

.image-foot {
  display: flex;
  justify-content: space-between;
  font-size: 10px;
  color: #6b6b85;
  font-variant-numeric: tabular-nums;
}

/* ---------- Viewer ---------- */
.viewer-mask {
  position: fixed;
  inset: 0;
  z-index: 2000;
  background: rgba(4, 4, 12, 0.78);
  backdrop-filter: blur(8px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 28px;
}

.viewer-card {
  position: relative;
  max-width: min(860px, 92vw);
  max-height: 90vh;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 14px;
  border-radius: 18px;
  background: rgba(18, 18, 34, 0.96);
  border: 1px solid rgba(255, 255, 255, 0.12);
  box-shadow: 0 30px 80px -30px rgba(0, 0, 0, 0.9);
}

.viewer-close {
  position: absolute;
  top: 12px;
  right: 12px;
  z-index: 2;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(10, 10, 20, 0.65);
  color: #d4d4e3;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  font-size: 16px;
}

.viewer-close:hover {
  color: #fff;
  border-color: rgba(255, 255, 255, 0.3);
}

.viewer-image-wrap {
  display: flex;
  align-items: center;
  justify-content: center;
  max-height: 72vh;
  overflow: hidden;
  border-radius: 12px;
  background: rgba(0, 0, 0, 0.35);
}

.viewer-image {
  max-width: 100%;
  max-height: 72vh;
  object-fit: contain;
  display: block;
}

.viewer-empty {
  padding: 60px 40px;
  color: #8e8ea8;
  font-size: 12px;
}

.viewer-info {
  padding: 2px 4px 2px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.viewer-prompt {
  font-size: 13px;
  color: #f5f5f7;
  line-height: 1.6;
  word-break: break-word;
}

.viewer-meta {
  font-size: 11px;
  color: #8e8ea8;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  word-break: break-all;
}

@media (max-width: 960px) {
  .studio-body {
    grid-template-columns: 1fr;
  }
  .hero {
    flex-direction: column;
    align-items: flex-start;
  }
  .hero-side {
    align-items: flex-start;
  }
}
</style>
