<script setup lang="ts">
import { nextTick, computed, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Delete } from '@element-plus/icons-vue'
import DOMPurify from 'dompurify'
import { marked } from 'marked'
import { useChatStore } from '@/stores/chat'
import type { ChatMessage } from '@/api/ai'

// marked 配置：单个换行也渲染成 <br>（聊天场景更符合直觉）
marked.setOptions({ breaks: true, async: false })

const chatStore = useChatStore()

const route = useRoute()
/** 嵌入 BasicLayout（/dashboard/ai-chat）时隐藏自带顶部导航，避免与布局顶栏重复 */
const embedded = computed(() => route.path.startsWith('/dashboard'))

const draft = ref('')
const messageWrap = ref<HTMLElement | null>(null)

/** 欢迎页快捷提问（点击填入输入框） */
const suggestions = [
  '用 markdown 展示一个 Java 21 虚拟线程的代码示例',
  '用表格对比线程池与虚拟线程的适用场景',
  '解释一下 SSE 流式传输的原理',
]

/** markdown → 净化后的 html（AI 回复是模型生成的 markdown） */
function renderMarkdown(content: string): string {
  return DOMPurify.sanitize(marked.parse(content) as string)
}

/* 流式期间 markdown 渲染节流：token 到达频率远高于视觉刷新率，
   全量 parse + sanitize 每个 token 跑一次会造成卡顿；用 rAF 合并到每帧最多一次 */
const streamingHtml = ref('')
let renderScheduled = false
watch(
  () => {
    const messages = chatStore.activeConversation?.messages
    const last = messages?.at(-1)
    return last?.role === 'assistant' ? last.content : ''
  },
  (content) => {
    if (renderScheduled) return
    renderScheduled = true
    requestAnimationFrame(() => {
      renderScheduled = false
      streamingHtml.value = content
    })
  },
)

/** 正在流式生成的最后一条消息用节流缓存渲染，其余消息直接渲染（一次性，便宜） */
function bubbleHtml(m: ChatMessage, index: number, messages: ChatMessage[]): string {
  if (chatStore.isGenerating && m.role === 'assistant' && index === messages.length - 1) {
    return streamingHtml.value
  }
  return renderMarkdown(m.content)
}

function formatTime(iso: string): string {
  return new Date(iso).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

const canSend = computed(() => draft.value.trim().length > 0 && !chatStore.isGenerating)

/** Enter 发送，Shift+Enter 换行；必须排除输入法组合状态——
    中文打字时按 Enter 确认候选词（isComposing/keyCode 229）不能当成发送 */
function onEnter(event: Event) {
  if (!(event instanceof KeyboardEvent)) return
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  sendDraft()
}

async function sendDraft() {
  const message = draft.value.trim()
  if (!message || chatStore.isGenerating) return
  draft.value = ''
  try {
    await chatStore.send(message)
  } catch (error) {
    // 用户主动点"停止"/"新建对话"触发的中断不是故障，不弹错误提示
    const aborted = error instanceof DOMException && error.name === 'AbortError'
    if (!aborted) {
      ElMessage.error(error instanceof Error ? error.message : '请求失败，请稍后重试')
    }
  } finally {
    scrollToBottom()
  }
}

function stopGenerating() {
  chatStore.stop()
}

function handleNewConversation() {
  if (chatStore.isGenerating) chatStore.stop()
  chatStore.newConversation()
}

function useSuggestion(text: string) {
  draft.value = text
}

function scrollToBottom() {
  const wrap = messageWrap.value
  if (wrap) wrap.scrollTop = wrap.scrollHeight
}

/* 自动滚底：rAF 节流（每帧最多一次），且用户主动上翻查看历史时不抢滚动 */
let stickToBottom = true
let scrollScheduled = false

function scheduleScroll() {
  if (scrollScheduled) return
  scrollScheduled = true
  requestAnimationFrame(() => {
    scrollScheduled = false
    if (stickToBottom) scrollToBottom()
  })
}

function onScroll() {
  const wrap = messageWrap.value
  if (!wrap) return
  stickToBottom = wrap.scrollHeight - wrap.scrollTop - wrap.clientHeight < 60
}

// 消息流式增长时滚底（切会话时强制回到底部并重新吸底）
watch(
  () => chatStore.activeConversation?.messages.map((m) => m.content.length).join(','),
  () => scheduleScroll(),
)
watch(
  () => chatStore.activeId,
  () => {
    stickToBottom = true
    nextTick(() => scrollToBottom())
  },
)

onMounted(() => {
  if (!chatStore.activeConversation) chatStore.newConversation()
  chatStore.loadModels()
  scrollToBottom()
})
</script>

<template>
  <div class="chat-page">
    <!-- 全页背景：与主页同一张 KV 夜景 + 压暗渐变 -->
    <div class="chat-bg" aria-hidden="true"></div>

    <!-- 顶部导航：主页同款品牌与链接（嵌入布局时隐藏） -->
    <header v-if="!embedded" class="nav">
      <RouterLink to="/" class="nav-brand">Anno<span>Soft</span></RouterLink>
      <nav class="nav-links">
        <RouterLink to="/">主页</RouterLink>
        <RouterLink to="/dashboard">进入系统</RouterLink>
      </nav>
    </header>

    <div class="chat-body">
      <!-- 左栏：历史会话（玻璃拟态面板） -->
      <aside class="sidebar">
        <button class="btn-new" @click="handleNewConversation">
          <span class="btn-new-plus">＋</span> 新建对话
        </button>
        <div class="conversation-list">
          <div
            v-for="c in chatStore.conversations"
            :key="c.id"
            class="conversation-item"
            :class="{ active: c.id === chatStore.activeId }"
            @click="chatStore.selectConversation(c.id)"
          >
            <div class="conversation-title">{{ c.title }}</div>
            <div class="conversation-meta">
              <span>{{ formatTime(c.updatedAt) }}</span>
              <el-popconfirm title="删除这段对话？" confirm-button-text="删除" cancel-button-text="取消"
                @confirm="chatStore.removeConversation(c.id)">
                <template #reference>
                  <el-icon class="delete-btn" @click.stop><Delete /></el-icon>
                </template>
              </el-popconfirm>
            </div>
          </div>
        </div>
      </aside>

      <!-- 右栏：消息流 + 输入框 -->
      <section class="chat-main">
        <div class="message-area" ref="messageWrap" @scroll="onScroll">
          <!-- 欢迎区：主页 hero 同款排版 -->
          <div v-if="!chatStore.activeConversation || chatStore.activeConversation.messages.length === 0"
            class="welcome">
            <p class="kicker">Anno AI</p>
            <h1 class="welcome-title">
              <span class="t-anon">随便</span>
              <span class="t-x">×</span>
              <span class="t-soyo">聊聊</span>
            </h1>
            <p class="welcome-sub">迷子でもいい、迷子でも進む。从这里开始你的第一段对话。</p>
            <div class="chips">
              <button v-for="s in suggestions" :key="s" class="chip" @click="useSuggestion(s)">
                {{ s }}
              </button>
            </div>
          </div>

          <template v-else>
            <div v-for="(m, i) in chatStore.activeConversation.messages" :key="m.id" class="message-row"
              :class="m.role === 'user' ? 'from-user' : 'from-ai'">
              <!-- AI 头像：品牌渐变圆标 -->
              <span v-if="m.role === 'assistant'" class="avatar" aria-hidden="true">AI</span>
              <div class="bubble" :class="m.role">
                <!-- AI 回复走 markdown 渲染；用户消息保持纯文本，防止自己注入 html -->
                <template v-if="m.role === 'assistant'">
                  <div class="markdown" v-html="bubbleHtml(m, i, chatStore.activeConversation.messages)"></div>
                </template>
                <template v-else>{{ m.content }}</template>
                <!-- 流式生成中的光标 -->
                <span v-if="m.role === 'assistant' && chatStore.isGenerating && m === chatStore.activeConversation.messages.at(-1)"
                  class="cursor">▍</span>
              </div>
            </div>
          </template>
        </div>

        <footer class="input-area">
          <el-input v-model="draft" type="textarea" :rows="3" resize="none"
            placeholder="输入消息，Enter 发送，Shift+Enter 换行" @keydown="onEnter" />
          <div class="input-actions">
            <el-select v-model="chatStore.selectedModel" class="model-select" size="small" placeholder="选择模型"
              popper-class="model-select-popper">
              <el-option v-for="m in chatStore.models" :key="m.id" :label="m.label" :value="m.id" />
            </el-select>
            <div class="input-actions-right">
              <span class="input-hint">{{ chatStore.isGenerating ? '生成中…' : '' }}</span>
              <button v-if="!chatStore.isGenerating" class="btn-send" :disabled="!canSend" @click="sendDraft">
                发送 ↵
              </button>
              <button v-else class="btn-stop" @click="stopGenerating">停止</button>
            </div>
          </div>
        </footer>
      </section>
    </div>
  </div>
</template>

<style scoped>
/* ---------- 与主页一致的底色体系 ---------- */
.chat-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  color: #f5f5f7;
  overflow: hidden;
}

/* 全页背景：与主页同款暗色渐变（fixed 铺满，内容浮于其上） */
.chat-bg {
  position: fixed;
  inset: 0;
  background: linear-gradient(160deg, #101018 0%, #16162a 45%, #101a2c 100%);
  z-index: -1;
}

.chat-bg::after {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(
    180deg,
    rgba(11, 11, 20, 0.82) 0%,
    rgba(11, 11, 20, 0.62) 40%,
    rgba(11, 11, 20, 0.9) 100%
  );
}

/* ---------- 顶部导航：主页同款 ---------- */
.nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  max-width: 1280px;
  width: 100%;
  margin: 0 auto;
  padding: 18px 32px;
  animation: fade-up 0.6s ease both;
}

.nav-brand {
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 1px;
  color: #f5f5f7;
  text-decoration: none;
}

.nav-brand span {
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.nav-links {
  display: flex;
  gap: 28px;
}

.nav-links a {
  color: #9a9ab0;
  text-decoration: none;
  font-size: 14px;
  transition: color 0.2s ease;
}

.nav-links a:hover {
  color: #f5f5f7;
}

/* ---------- 主体两栏 ---------- */
.chat-body {
  display: flex;
  gap: 20px;
  flex: 1;
  min-height: 0;
  max-width: 1280px;
  width: 100%;
  margin: 0 auto;
  padding: 0 32px 24px;
}

/* 玻璃拟态面板：主页卡片同配方（半透明白 + 细边 + 背景模糊 + 大圆角） */
.sidebar,
.chat-main {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  border-radius: 20px;
  animation: fade-up 0.7s 0.1s ease both;
}

/* ---------- 左栏：历史会话 ---------- */
.sidebar {
  display: flex;
  flex-direction: column;
  width: 272px;
  flex-shrink: 0;
  padding: 16px 12px;
  min-height: 0;
}

.btn-new {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 11px 0;
  border: none;
  border-radius: 12px;
  font-size: 14px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.35s ease;
}

.btn-new:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 34px -12px rgba(255, 77, 109, 0.55);
}

.btn-new-plus {
  font-size: 15px;
}

.conversation-list {
  flex: 1;
  overflow-y: auto;
  margin-top: 14px;
  min-height: 0;
}

/* 深色滚动条 */
.conversation-list::-webkit-scrollbar {
  width: 4px;
}

.conversation-list::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.14);
  border-radius: 2px;
}

.conversation-item {
  position: relative;
  padding: 10px 12px;
  border-radius: 12px;
  cursor: pointer;
  transition: background-color 0.2s ease;
}

.conversation-item:hover {
  background: rgba(255, 255, 255, 0.05);
}

/* 选中项：粉色主题微光 + 左侧渐变条（anon 主题色系） */
.conversation-item.active {
  background: rgba(255, 77, 109, 0.1);
}

.conversation-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 20%;
  bottom: 20%;
  width: 3px;
  border-radius: 2px;
  background: linear-gradient(180deg, #ff8fab, #ff2e63);
}

.conversation-title {
  font-size: 14px;
  color: #f5f5f7;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conversation-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 4px;
  font-size: 12px;
  color: #6b6b85;
}

.delete-btn {
  visibility: hidden;
  color: #6b6b85;
}

.delete-btn:hover {
  color: #ff8fab;
}

.conversation-item:hover .delete-btn {
  visibility: visible;
}

/* ---------- 右栏 ---------- */
.chat-main {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
}

.message-area {
  flex: 1;
  overflow-y: auto;
  padding: 28px 32px;
  scroll-behavior: smooth;
}

.message-area::-webkit-scrollbar {
  width: 5px;
}

.message-area::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.14);
  border-radius: 3px;
}

/* ---------- 欢迎区：主页 hero 同款排版 ---------- */
.welcome {
  max-width: 560px;
  margin: 0 auto;
  padding-top: 9vh;
  text-align: center;
}

.kicker {
  font-size: 13px;
  letter-spacing: 4px;
  text-transform: uppercase;
  color: #9a9ab0;
  margin-bottom: 16px;
}

.welcome-title {
  font-size: clamp(36px, 5vw, 56px);
  font-weight: 800;
  line-height: 1.15;
  letter-spacing: 2px;
}

.t-anon {
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.t-soyo {
  background: linear-gradient(135deg, #a5e8f5, #4d9de0);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.t-x {
  color: #6b6b85;
  margin: 0 10px;
  font-weight: 400;
}

.welcome-sub {
  margin-top: 14px;
  color: #9a9ab0;
  font-size: 15px;
}

/* 快捷提问 chips：主页 tag 同配方 */
.chips {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 32px;
}

.chip {
  padding: 11px 18px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
  font-size: 14px;
  cursor: pointer;
  transition: color 0.2s ease, border-color 0.2s ease, background-color 0.2s ease;
}

.chip:hover {
  color: #f5f5f7;
  border-color: rgba(255, 143, 171, 0.45);
  background: rgba(255, 77, 109, 0.08);
}

/* ---------- 消息气泡 ---------- */
.message-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin-bottom: 20px;
  animation: fade-up 0.35s ease both;
}

.message-row.from-user {
  justify-content: flex-end;
}

.message-row.from-ai {
  justify-content: flex-start;
}

/* AI 头像：品牌双色渐变圆标 */
.avatar {
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  box-shadow: 0 6px 18px -6px rgba(255, 77, 109, 0.5);
}

.bubble {
  max-width: 76%;
  padding: 12px 16px;
  border-radius: 16px;
  font-size: 14px;
  line-height: 1.75;
  word-break: break-word;
}

/* 用户消息：anon 粉渐变（与"新建对话"按钮同色系） */
.bubble.user {
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  color: #fff;
  border-top-right-radius: 4px;
  box-shadow: 0 10px 30px -14px rgba(255, 77, 109, 0.5);
}

/* AI 消息：玻璃面板（与侧栏同配方，更浅一档保证可读） */
.bubble.assistant {
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  color: #e8e8f0;
  border-top-left-radius: 4px;
}

/* 流式光标 */
.cursor {
  display: inline-block;
  animation: blink 1s step-start infinite;
  color: #ff8fab;
}

@keyframes blink {
  50% {
    opacity: 0;
  }
}

/* markdown 内容样式（v-html 注入的内容不受 scoped 限制，需 :deep；配色对齐暗色主题） */
.markdown :deep(p) {
  margin: 0 0 8px;
}

.markdown :deep(p:last-child) {
  margin-bottom: 0;
}

.markdown :deep(h1),
.markdown :deep(h2),
.markdown :deep(h3),
.markdown :deep(h4) {
  margin: 14px 0 8px;
  color: #fff;
  line-height: 1.4;
}

.markdown :deep(h1) {
  font-size: 20px;
}

.markdown :deep(h2) {
  font-size: 18px;
}

.markdown :deep(h3) {
  font-size: 16px;
}

.markdown :deep(a) {
  color: #7fd0ea;
}

.markdown :deep(pre) {
  margin: 10px 0;
  padding: 14px;
  background: rgba(11, 11, 20, 0.85);
  border: 1px solid rgba(255, 255, 255, 0.08);
  color: #c9d4e3;
  border-radius: 12px;
  overflow-x: auto;
  font-size: 13px;
  /* 长代码行横向滚动条暗色化：系统默认亮色滚动条在暗色气泡里非常突兀 */
  scrollbar-width: thin;
  scrollbar-color: rgba(255, 255, 255, 0.18) transparent;
}

.markdown :deep(pre)::-webkit-scrollbar {
  height: 6px;
}

.markdown :deep(pre)::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.18);
  border-radius: 3px;
}

.markdown :deep(code) {
  font-family: 'JetBrains Mono', Menlo, Consolas, monospace;
}

.markdown :deep(:not(pre) > code) {
  padding: 2px 6px;
  background: rgba(255, 255, 255, 0.1);
  border-radius: 5px;
  font-size: 13px;
  color: #ffb3c6;
}

.markdown :deep(ul),
.markdown :deep(ol) {
  margin: 8px 0;
  padding-left: 22px;
}

.markdown :deep(table) {
  border-collapse: collapse;
  margin: 10px 0;
  font-size: 13px;
}

.markdown :deep(th),
.markdown :deep(td) {
  border: 1px solid rgba(255, 255, 255, 0.12);
  padding: 6px 12px;
}

.markdown :deep(th) {
  background: rgba(255, 255, 255, 0.05);
  color: #fff;
}

.markdown :deep(blockquote) {
  margin: 10px 0;
  padding: 6px 14px;
  border-left: 3px solid #ff2e63;
  background: rgba(255, 77, 109, 0.07);
  border-radius: 0 8px 8px 0;
  color: #9a9ab0;
}

.markdown :deep(hr) {
  border: none;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  margin: 14px 0;
}

/* ---------- 输入区 ---------- */
.input-area {
  padding: 14px 20px 16px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

/* Element Plus textarea 暗色化 */
.input-area :deep(.el-textarea__inner) {
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.1);
  color: #f5f5f7;
  border-radius: 14px;
  padding: 12px 14px;
  font-size: 14px;
  line-height: 1.6;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
  box-shadow: none;
}

.input-area :deep(.el-textarea__inner::placeholder) {
  color: #6b6b85;
}

.input-area :deep(.el-textarea__inner:focus) {
  border-color: rgba(255, 143, 171, 0.55);
  box-shadow: 0 0 0 2px rgba(255, 77, 109, 0.12);
}

.input-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
}

.input-actions-right {
  display: flex;
  align-items: center;
  gap: 12px;
}

/* 模型下拉：暗色玻璃（与输入框同配方） */
.model-select {
  width: 190px;
}

.model-select :deep(.el-select__wrapper) {
  background: rgba(255, 255, 255, 0.04);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
  border-radius: 10px;
  min-height: 32px;
}

.model-select :deep(.el-select__wrapper.is-focused) {
  box-shadow: 0 0 0 1px rgba(255, 143, 171, 0.55) inset;
}

.model-select :deep(.el-select__placeholder),
.model-select :deep(.el-select__selected-item) {
  color: #f5f5f7;
}

.model-select :deep(.el-select__placeholder.is-transparent) {
  color: #6b6b85;
}

.model-select :deep(.el-select__caret) {
  color: #9a9ab0;
}

.input-hint {
  font-size: 12px;
  color: #6b6b85;
}

/* 发送按钮：anon 粉渐变，hover 上浮（主页卡片同款动效） */
.btn-send {
  padding: 9px 26px;
  border: none;
  border-radius: 999px;
  font-size: 14px;
  font-weight: 600;
  color: #fff;
  background: linear-gradient(135deg, #ff8fab, #ff2e63);
  cursor: pointer;
  transition: transform 0.2s ease, box-shadow 0.35s ease, opacity 0.2s ease;
}

.btn-send:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 14px 34px -12px rgba(255, 77, 109, 0.55);
}

.btn-send:disabled {
  opacity: 0.35;
  cursor: not-allowed;
}

/* 停止按钮：soyo 蓝玻璃 */
.btn-stop {
  padding: 9px 26px;
  border-radius: 999px;
  font-size: 14px;
  font-weight: 600;
  color: #7fd0ea;
  background: rgba(77, 157, 224, 0.12);
  border: 1px solid rgba(127, 208, 234, 0.4);
  cursor: pointer;
  transition: background-color 0.2s ease, transform 0.2s ease;
}

.btn-stop:hover {
  background: rgba(77, 157, 224, 0.2);
  transform: translateY(-2px);
}

/* ---------- 动画 ---------- */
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
  .nav,
  .sidebar,
  .chat-main,
  .message-row {
    animation: none;
  }
}
</style>

<style>
/* 模型下拉面板 teleport 到 body，scoped 样式不到达，用专用 popper-class 限定的全局样式 */
.model-select-popper.el-popper {
  background: #1c1c28;
  border: 1px solid rgba(255, 255, 255, 0.12);
}

.model-select-popper .el-popper__arrow::before {
  background: #1c1c28;
  border-color: rgba(255, 255, 255, 0.12);
}

.model-select-popper .el-select-dropdown__item {
  color: #c9c9d8;
}

.model-select-popper .el-select-dropdown__item.is-hovering {
  background: rgba(255, 255, 255, 0.06);
}

.model-select-popper .el-select-dropdown__item.is-selected {
  color: #ff8fab;
  font-weight: 600;
}
</style>
