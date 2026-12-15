import { defineStore } from 'pinia'
import { computed, ref, watch } from 'vue'
import { fetchChatModels, streamChat } from '@/api/ai'
import type { ChatMessage, ChatModelOption, Conversation } from '@/api/ai'

const CHATS_KEY = 'anno_chats'
const MODEL_KEY = 'anno_chat_model'

function uid(): string {
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 8)
}

/**
 * 聊天状态：历史会话持久化到 localStorage（后端暂无会话接口）；
 * send() 消费 SSE 流，逐 token 更新当前 assistant 消息
 */
export const useChatStore = defineStore('chat', () => {
  const conversations = ref<Conversation[]>(load())
  const activeId = ref<string>(conversations.value[0]?.id ?? '')
  const isGenerating = ref(false)
  let abortController: AbortController | null = null

  /** 可选对话模型与当前选择（全局生效，localStorage 持久化；空值发送时由后端兜底默认模型） */
  const models = ref<ChatModelOption[]>([])
  const selectedModel = ref(localStorage.getItem(MODEL_KEY) ?? '')
  watch(selectedModel, (value) => localStorage.setItem(MODEL_KEY, value))

  async function loadModels(): Promise<void> {
    try {
      models.value = await fetchChatModels()
    } catch {
      return // request.ts 已统一弹错误提示；拉取失败下拉留空，发送走后端默认模型
    }
    // 持久化的选择不在白名单（后端改配置/首次进入）时回落到首项
    if (!models.value.some((m) => m.id === selectedModel.value)) {
      selectedModel.value = models.value[0]?.id ?? ''
    }
  }

  const activeConversation = computed(
    () => conversations.value.find((c) => c.id === activeId.value) ?? null,
  )

  // 持久化（防抖）：流式期间每个 token 都会触发变更，不能每次都 JSON.stringify 全量写盘
  let saveTimer: ReturnType<typeof setTimeout> | undefined
  watch(
    conversations,
    (list) => {
      clearTimeout(saveTimer)
      saveTimer = setTimeout(() => localStorage.setItem(CHATS_KEY, JSON.stringify(list)), 300)
    },
    { deep: true },
  )

  function load(): Conversation[] {
    try {
      return JSON.parse(localStorage.getItem(CHATS_KEY) ?? '[]')
    } catch {
      return []
    }
  }

  function newConversation(): string {
    const conversation: Conversation = {
      id: uid(),
      title: '新对话',
      messages: [],
      createdAt: new Date().toISOString(),
      updatedAt: new Date().toISOString(),
    }
    conversations.value.unshift(conversation)
    activeId.value = conversation.id
    return conversation.id
  }

  function selectConversation(id: string) {
    activeId.value = id
  }

  function removeConversation(id: string) {
    const index = conversations.value.findIndex((c) => c.id === id)
    if (index === -1) return
    if (id === activeId.value && isGenerating.value) stop()
    conversations.value.splice(index, 1)
    if (activeId.value === id) activeId.value = conversations.value[0]?.id ?? ''
  }

  function appendMessage(role: ChatMessage['role'], content: string): ChatMessage {
    const conversation = activeConversation.value
    if (!conversation) throw new Error('没有激活的会话')
    const message: ChatMessage = { id: uid(), role, content, time: new Date().toISOString() }
    conversation.messages.push(message)
    conversation.updatedAt = message.time
    return message
  }

  /** 发送消息并消费流式回复；需先有激活会话（页面保证，没有则自动新建） */
  async function send(message: string): Promise<void> {
    if (!activeConversation.value) newConversation()
    appendMessage('user', message)

    // 预创建 assistant 消息占位，流式期间逐 token 追加
    const assistant = appendMessage('assistant', '')
    isGenerating.value = true
    abortController = new AbortController()
    try {
      await streamChat(message, {
        model: selectedModel.value || undefined,
        signal: abortController.signal,
        onToken: (token) => {
          assistant.content += token
        },
      })
    } finally {
      isGenerating.value = false
      abortController = null
      // 中断/异常时清掉空占位消息
      const conversation = activeConversation.value
      if (conversation && !assistant.content.trim()) {
        conversation.messages = conversation.messages.filter((m) => m.id !== assistant.id)
      }
      // 按首条用户消息回填标题
      if (conversation) {
        const firstUser = conversation.messages.find((m) => m.role === 'user')
        if (firstUser) conversation.title = firstUser.content.slice(0, 20)
      }
    }
  }

  /** 用户主动停止生成（已有内容保留） */
  function stop() {
    abortController?.abort()
  }

  return { conversations, activeId, isGenerating, activeConversation, models, selectedModel, loadModels, newConversation, selectConversation, removeConversation, send, stop }
})
