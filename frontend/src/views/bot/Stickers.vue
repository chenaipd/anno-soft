<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { deleteBotSticker, deleteBotStickersBatch, listBotStickers } from '@/api/bot'
import type { BotSticker } from '@/api/bot'
import { fetchApiBlobUrl } from '@/api/request'

const PAGE_SIZE = 24

const items = ref<BotSticker[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(true)

/** 本地持久图片经后端代理取出后转 object URL 显示，不再直接依赖会过期的 QQ rkey 直链 */
const imageUrls = reactive<Record<string, string>>({})
const imageLoading = reactive<Record<string, boolean>>({})
const imageFailed = reactive<Record<string, boolean>>({})
let imageSeq = 0

function clearImages() {
  for (const key of Object.keys(imageUrls)) {
    URL.revokeObjectURL(imageUrls[key])
    delete imageUrls[key]
  }
  for (const key of Object.keys(imageLoading)) {
    delete imageLoading[key]
  }
  for (const key of Object.keys(imageFailed)) {
    delete imageFailed[key]
  }
}

async function loadOneImage(sticker: BotSticker, seq: number) {
  imageLoading[sticker.id] = true
  imageFailed[sticker.id] = false
  try {
    const url = await fetchApiBlobUrl(sticker.imageUrl)
    if (seq !== imageSeq) {
      URL.revokeObjectURL(url)
      return
    }
    if (imageUrls[sticker.id]) {
      URL.revokeObjectURL(imageUrls[sticker.id])
    }
    imageUrls[sticker.id] = url
  } catch {
    if (seq === imageSeq) {
      imageFailed[sticker.id] = true
    }
  } finally {
    if (seq === imageSeq) {
      imageLoading[sticker.id] = false
    }
  }
}

/** 并发上限 4：缺缓存的表情会触发后端同步补拉，避免整页同时打满协议端/QQ 图床 */
async function loadImages(list: BotSticker[], seq: number) {
  const queue = [...list]
  const worker = async () => {
    while (queue.length > 0 && seq === imageSeq) {
      const item = queue.shift()
      if (!item) break
      await loadOneImage(item, seq)
    }
  }
  const workers = Array.from({ length: Math.min(4, queue.length) }, () => worker())
  await Promise.all(workers)
}

function retryImage(sticker: BotSticker) {
  void loadOneImage(sticker, imageSeq)
}

/** 选中集合不跨页：翻页/重载即清空，避免带着看不见的旧选择去删 */
const selected = ref<Set<number>>(new Set())

const allSelected = computed(() =>
  items.value.length > 0 && items.value.every(s => selected.value.has(s.id)))
const someSelected = computed(() => items.value.some(s => selected.value.has(s.id)))

function toggle(s: BotSticker, v: unknown) {
  const next = new Set(selected.value)
  if (v) next.add(s.id)
  else next.delete(s.id)
  selected.value = next
}

function toggleAll(v: unknown) {
  selected.value = v ? new Set(items.value.map(s => s.id)) : new Set()
}

async function load() {
  loading.value = true
  try {
    const result = await listBotStickers(page.value, PAGE_SIZE)
    imageSeq += 1
    clearImages()
    items.value = result.items
    total.value = result.total
    void loadImages(result.items, imageSeq)
  } finally {
    loading.value = false
  }
}

/** 后端返回 LocalDateTime.toString()（ISO），展示成易读的本地格式 */
function formatTime(iso: string): string {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

/** 来源 group:123456789 → 群 123456789 */
function formatSource(source: string | null): string {
  if (!source) return '—'
  const [type, id] = source.split(':')
  if (type === 'group') return `群 ${id}`
  if (type === 'private') return `私聊 ${id}`
  return source
}

async function onDelete(sticker: BotSticker) {
  await deleteBotSticker(sticker.id)
  ElMessage.success('已删除')
  const next = new Set(selected.value)
  next.delete(sticker.id)
  selected.value = next
  // 当前页删空时回退一页，避免停在空页
  if (items.value.length === 1 && page.value > 1) {
    page.value -= 1
  }
  await load()
}

async function onBatchDelete() {
  const ids = [...selected.value]
  if (ids.length === 0) return
  const deleted = await deleteBotStickersBatch(ids)
  ElMessage.success(`已删除 ${deleted} 张`)
  selected.value = new Set()
  // 当前页整页删空时回退一页
  if (items.value.length <= ids.length && page.value > 1) {
    page.value -= 1
  }
  await load()
}

function onPage(next: number) {
  selected.value = new Set()
  page.value = next
  load()
}

/**
 * 鼠标框选（橡皮筋）：在格子/空白处按下拖动画矩形，松开选中与矩形相交的格子；
 * Ctrl/Cmd 拖拽在原选择上追加，普通拖拽重新选择。从控件（勾选框/按钮）上按下不走框选。
 */
const gridEl = ref<HTMLElement | null>(null)
const rubber = ref<{ x1: number; y1: number; x2: number; y2: number } | null>(null)
const rubberHover = ref<Set<number>>(new Set())
let pressReady = false // 已按下但位移未超阈值：区分点击（开预览/勾选）与拖拽
let dragging = false
let additive = false
let startX = 0
let startY = 0
let suppressNextClick = false

const RUBBER_THRESHOLD_PX = 4

function onGridMouseDown(e: MouseEvent) {
  if (e.button !== 0) return
  const el = e.target as HTMLElement
  if (el.closest('button, .el-checkbox')) return
  pressReady = true
  startX = e.clientX
  startY = e.clientY
  additive = e.ctrlKey || e.metaKey
  window.addEventListener('mousemove', onRubberMove)
  window.addEventListener('mouseup', onRubberEnd)
}

function onRubberMove(e: MouseEvent) {
  if (!pressReady) return
  if (!dragging && (Math.abs(e.clientX - startX) > RUBBER_THRESHOLD_PX
    || Math.abs(e.clientY - startY) > RUBBER_THRESHOLD_PX)) {
    dragging = true
    if (!additive) selected.value = new Set()
  }
  if (!dragging) return
  e.preventDefault()
  rubber.value = { x1: startX, y1: startY, x2: e.clientX, y2: e.clientY }
  rubberHover.value = idsInRubber()
}

/** 矩形与格子相交即选中（文件管理器惯例），格子数 ≤ 单页 24 张，逐个求交足够快 */
function idsInRubber(): Set<number> {
  const r = rubber.value
  const root = gridEl.value
  if (!r || !root) return new Set()
  const x1 = Math.min(r.x1, r.x2)
  const x2 = Math.max(r.x1, r.x2)
  const y1 = Math.min(r.y1, r.y2)
  const y2 = Math.max(r.y1, r.y2)
  const ids = new Set<number>()
  for (const cell of root.querySelectorAll<HTMLElement>('[data-sticker-id]')) {
    const b = cell.getBoundingClientRect()
    if (b.left < x2 && b.right > x1 && b.top < y2 && b.bottom > y1) {
      ids.add(Number(cell.dataset.stickerId))
    }
  }
  return ids
}

function onRubberEnd() {
  window.removeEventListener('mousemove', onRubberMove)
  window.removeEventListener('mouseup', onRubberEnd)
  if (dragging) {
    const base = additive ? new Set(selected.value) : new Set<number>()
    for (const id of rubberHover.value) base.add(id)
    selected.value = base
    // 松手后紧跟着的那次 click 会落在图片/格子上，拦掉防止误开大图预览
    suppressNextClick = true
    setTimeout(() => { suppressNextClick = false }, 0)
  }
  pressReady = false
  dragging = false
  rubber.value = null
  rubberHover.value = new Set()
}

/** capture 阶段在 el-image 自己的 click 之前执行，stopPropagation 即可拦下预览 */
function onClickCapture(e: MouseEvent) {
  if (suppressNextClick) {
    e.stopPropagation()
    e.preventDefault()
  }
}

const rubberStyle = computed(() => {
  const r = rubber.value
  if (!r) return {}
  return {
    left: `${Math.min(r.x1, r.x2)}px`,
    top: `${Math.min(r.y1, r.y2)}px`,
    width: `${Math.abs(r.x2 - r.x1)}px`,
    height: `${Math.abs(r.y2 - r.y1)}px`,
  }
})

onBeforeUnmount(() => {
  imageSeq += 1
  clearImages()
  window.removeEventListener('mousemove', onRubberMove)
  window.removeEventListener('mouseup', onRubberEnd)
})

onMounted(load)
</script>

<template>
  <div class="stickers">
    <section class="glass-card">
      <div class="card-header">
        表情包库
        <code class="endpoint">共 {{ total }} 张</code>
      </div>
      <p class="card-sub">bot 自动收集群聊/私聊里出现的动画表情；不想让它当表情补发的，删掉即可。支持勾选或在空白处拖拽框选后批量删除</p>

      <div v-if="loading" class="state">加载中…</div>
      <div v-else-if="items.length === 0" class="state">库里还没有表情——在群里发几个动画表情就会自动收进来</div>

      <template v-else>
        <div class="toolbar">
          <el-checkbox :model-value="allSelected" :indeterminate="someSelected && !allSelected"
            @change="toggleAll">全选本页</el-checkbox>
          <span class="sel-count">已选 {{ selected.size }} 张</span>
          <el-popconfirm :title="`删除选中的 ${selected.size} 张表情？`" confirm-button-text="删除"
            cancel-button-text="取消" confirm-button-type="danger" width="200" @confirm="onBatchDelete">
            <template #reference>
              <el-button size="small" type="danger" plain :disabled="selected.size === 0">批量删除</el-button>
            </template>
          </el-popconfirm>
        </div>

        <div ref="gridEl" class="grid" @mousedown="onGridMouseDown" @click.capture="onClickCapture">
          <div v-for="s in items" :key="s.id" class="cell"
            :class="{ picking: rubberHover.has(s.id), picked: selected.has(s.id) }" :data-sticker-id="s.id">
            <el-checkbox class="pick" :model-value="selected.has(s.id)" @change="v => toggle(s, v)" />
            <el-image v-if="imageUrls[s.id]" :src="imageUrls[s.id]" fit="cover" class="pic"
              :preview-src-list="[imageUrls[s.id]]" preview-teleported hide-on-click-modal>
              <template #error>
                <div class="pic-hint">加载失败</div>
              </template>
            </el-image>
            <div v-else-if="imageFailed[s.id]" class="pic pic-status">
              <span>暂无缓存</span>
              <button type="button" class="retry-btn" @click.stop="retryImage(s)">重试</button>
            </div>
            <div v-else class="pic pic-status">
              <span>加载中…</span>
            </div>
            <div class="meta">
              <span class="summary" :title="s.summary ?? ''">{{ s.summary || '（无描述）' }}</span>
              <span class="sub">{{ s.hitCount }} 次 · {{ s.hasLocal ? '已缓存' : '未缓存' }} · {{ formatSource(s.sourceChat) }} · {{ formatTime(s.lastSeen) }}</span>
            </div>
            <el-popconfirm title="删除这张表情？" confirm-button-text="删除" cancel-button-text="取消"
              confirm-button-type="danger" width="180" @confirm="onDelete(s)">
              <template #reference>
                <el-button class="del" size="small" text type="danger">删除</el-button>
              </template>
            </el-popconfirm>
          </div>
        </div>

        <div class="pager">
          <el-pagination background layout="prev, pager, next" :total="total" :page-size="PAGE_SIZE"
            :current-page="page" @current-change="onPage" />
        </div>
      </template>
    </section>

    <div v-if="rubber" class="rubber" :style="rubberStyle" />
  </div>
</template>

<style scoped>
.stickers {
  max-width: 1200px;
  margin: 0 auto;
  width: 100%;
}

/* 玻璃卡片：Dashboard 同配方 */
.glass-card {
  padding: 28px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  animation: fade-up 0.7s ease both;
}

.card-header {
  display: flex;
  align-items: center;
  font-size: 15px;
  font-weight: 600;
}

.endpoint {
  margin-left: auto;
  font-size: 12px;
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 6px;
  padding: 2px 8px;
}

.card-sub {
  color: #9a9ab0;
  font-size: 13px;
  line-height: 1.8;
  margin-top: 6px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 16px;
  padding: 8px 12px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
}

.sel-count {
  color: #9a9ab0;
  font-size: 13px;
}

.state {
  color: #9a9ab0;
  font-size: 14px;
  text-align: center;
  padding: 48px 0;
}

/* 网格：自适应列数；拖拽框选期间禁止文本选中 */
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 14px;
  margin-top: 16px;
  user-select: none;
}

.cell {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  transition: border-color 0.2s ease, background 0.2s ease;
}

.cell:hover {
  border-color: rgba(255, 255, 255, 0.18);
}

.cell.picking {
  border-color: rgba(120, 170, 255, 0.8);
}

.cell.picked {
  border-color: rgba(120, 170, 255, 0.55);
  background: rgba(120, 170, 255, 0.08);
}

.pick {
  position: absolute;
  top: 6px;
  left: 8px;
  z-index: 2;
  height: 22px;
  margin-right: 0;
}

.pick :deep(.el-checkbox__inner) {
  background: rgba(15, 15, 25, 0.45);
  border-color: rgba(255, 255, 255, 0.55);
}

.pic {
  display: block;
  width: 100%;
  aspect-ratio: 1 / 1;
  border-radius: 8px;
  overflow: hidden;
  background: rgba(0, 0, 0, 0.25);
}

.pic :deep(.el-image__inner) {
  width: 100%;
  height: 100%;
}

.pic-hint {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #6b6b85;
  font-size: 12px;
}

.pic-status {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: #6b6b85;
  font-size: 12px;
}

.retry-btn {
  padding: 2px 10px;
  border-radius: 6px;
  border: 1px solid rgba(110, 198, 232, 0.3);
  background: rgba(110, 198, 232, 0.08);
  color: #9bd8ef;
  font-size: 11px;
  cursor: pointer;
  transition: background-color 0.18s ease;
}

.retry-btn:hover {
  background: rgba(110, 198, 232, 0.16);
}

.meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.summary {
  color: #f5f5f7;
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sub {
  color: #6b6b85;
  font-size: 11px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.del {
  align-self: flex-start;
  height: 22px;
  padding: 0;
}

.pager {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}

/* 橡皮筋矩形：fixed 跟随鼠标视口坐标，不响应指针事件 */
.rubber {
  position: fixed;
  border: 1px solid rgba(120, 170, 255, 0.8);
  background: rgba(120, 170, 255, 0.18);
  border-radius: 4px;
  pointer-events: none;
  z-index: 2000;
}

@keyframes fade-up {
  from {
    opacity: 0;
    transform: translateY(16px);
  }

  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@media (prefers-reduced-motion: reduce) {
  .glass-card {
    animation: none;
  }
}
</style>
