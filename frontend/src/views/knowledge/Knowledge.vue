<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { UploadRequestOptions } from 'element-plus'
import { UploadFilled, WarningFilled, Right, Refresh } from '@element-plus/icons-vue'
import {
  deleteKnowledgeDoc,
  getKnowledgeStatus,
  listKnowledgeDocs,
  uploadKnowledgeDoc,
} from '@/api/knowledge'
import type { KnowledgeDoc, KnowledgeStatus } from '@/api/knowledge'

const MAX_SIZE_BYTES = 10 * 1024 * 1024
const ALLOWED_EXT = ['.md', '.txt', '.pdf', '.docx']

const status = ref<KnowledgeStatus | null>(null)
const docs = ref<KnowledgeDoc[]>([])
const loading = ref(true)
const uploading = ref(false)

async function loadAll() {
  loading.value = true
  try {
    const st = await getKnowledgeStatus()
    status.value = st
    if (st.ragEnabled) {
      docs.value = await listKnowledgeDocs()
    } else {
      docs.value = []
    }
  } finally {
    loading.value = false
  }
}

function beforeUpload(file: File): boolean {
  const lower = file.name.toLowerCase()
  const okExt = ALLOWED_EXT.some((ext) => lower.endsWith(ext))
  if (!okExt) {
    ElMessage.warning('仅支持 .md / .txt / .pdf / .docx 文档')
    return false
  }
  if (file.size > MAX_SIZE_BYTES) {
    ElMessage.warning('单文件大小不能超过 10 MB')
    return false
  }
  return true
}

async function handleUpload(options: UploadRequestOptions) {
  uploading.value = true
  try {
    const created = await uploadKnowledgeDoc(options.file)
    ElMessage.success(`入库成功：${created.fileName}（${created.chunkCount} 切片）`)
    await loadAll()
  } finally {
    uploading.value = false
  }
}

async function onDelete(doc: KnowledgeDoc) {
  await deleteKnowledgeDoc(doc.id)
  ElMessage.success(`已删除文档：${doc.fileName}`)
  await loadAll()
}

function formatSize(bytes: number | null): string {
  if (bytes == null || bytes < 0) return '—'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}

function formatTime(iso: string | null): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

onMounted(loadAll)
</script>

<template>
  <div class="knowledge-page">
    <!-- 顶部健康状态条 -->
    <section class="glass-card status-panel">
      <div class="status-top">
        <div class="status-title-wrap">
          <span class="dot" :class="status?.ragStoreReady ? 'ok' : status?.ragEnabled ? 'warn' : 'off'"></span>
          <span class="panel-title">RAG 知识库健康状态</span>
          <el-tag
            size="small"
            effect="dark"
            :type="status?.ragStoreReady ? 'success' : status?.ragEnabled ? 'warning' : 'info'"
          >
            {{
              !status
                ? '检测中'
                : !status.ragEnabled
                  ? 'RAG 未启用'
                  : status.ragStoreReady
                    ? '向量索引就绪'
                    : '索引文件缺失'
            }}
          </el-tag>
        </div>
        <div class="status-actions">
          <el-button size="small" :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
          <RouterLink to="/dashboard/ai-chat" class="chat-link">
            去 AI 对话测试检索
            <el-icon><Right /></el-icon>
          </RouterLink>
        </div>
      </div>

      <div class="status-meta">
        <span>Embedding 模型：<code>{{ status?.embeddingModel || '未配置' }}</code></span>
        <span>存储路径：<code>{{ status?.storePath || 'data/rag/vector-store.json' }}</code></span>
        <span>已入库：<b>{{ status?.docCount ?? 0 }}</b> 篇 / <b>{{ status?.chunkCount ?? 0 }}</b> 切片</span>
      </div>

      <div v-if="status && status.ragEnabled && !status.ragStoreReady" class="amber-banner">
        <el-icon><WarningFilled /></el-icon>
        <span>向量索引尚未生成，请上传非隐私 MD/TXT/PDF 重建索引</span>
      </div>
      <div v-else-if="status && !status.ragEnabled" class="muted-banner">
        当前 <code>anno.rag.enabled=false</code>，上传/删除接口未装配；开启后即可在线管理知识库。
      </div>
    </section>

    <!-- 上传区 -->
    <section class="glass-card upload-panel">
      <div class="card-header">
        <span>文档上传与切块入库</span>
        <code class="endpoint">POST /api/knowledge/docs · timeout 60s</code>
      </div>
      <el-upload
        drag
        :show-file-list="false"
        :disabled="!status?.ragEnabled || uploading"
        accept=".md,.txt,.pdf,.docx"
        :before-upload="beforeUpload"
        :http-request="handleUpload"
        class="rag-upload"
      >
        <div v-loading="uploading" element-loading-text="正在解析与向量化入库…" element-loading-background="rgba(16, 16, 30, 0.72)" class="upload-inner">
          <el-icon class="upload-icon"><UploadFilled /></el-icon>
          <div class="upload-text">将文档拖到此处，或 <em>点击选择文件</em></div>
          <div class="upload-hint">支持 .md / .txt / .pdf / .docx，单文件不超过 10 MB（上传请勿包含个人隐私）</div>
        </div>
      </el-upload>
    </section>

    <!-- 文档列表 -->
    <section class="glass-card list-panel">
      <div class="card-header">
        <span>已入库文档</span>
        <span class="count">共 {{ docs.length }} 篇</span>
      </div>

      <div v-if="loading" class="state">加载中…</div>
      <div v-else-if="docs.length === 0" class="state">
        暂无知识库文档，可在上方拖拽上传测试文档（如 README.md）
      </div>
      <el-table v-else :data="docs" class="table">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="fileName" label="文件名" min-width="220" show-overflow-tooltip />
        <el-table-column label="切片数" width="110" align="right">
          <template #default="{ row }">
            <el-tag size="small" effect="plain" type="info">{{ row.chunkCount }} chunks</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="文件大小" width="120" align="right">
          <template #default="{ row }">{{ formatSize(row.fileSize) }}</template>
        </el-table-column>
        <el-table-column label="入库时间" width="190">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110" fixed="right">
          <template #default="{ row }">
            <el-popconfirm
              :title="`确认删除文档 ${row.fileName} 及其向量切片？`"
              confirm-button-text="删除"
              cancel-button-text="取消"
              confirm-button-type="danger"
              width="260"
              @confirm="onDelete(row as KnowledgeDoc)"
            >
              <template #reference>
                <el-button size="small" text type="danger">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.knowledge-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1280px;
  margin: 0 auto;
  width: 100%;
}

.glass-card {
  padding: 22px 24px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
}

.status-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.status-title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
}

.panel-title {
  font-size: 15px;
  font-weight: 600;
  color: #f5f5f7;
}

.status-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.chat-link {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12.5px;
  color: #6ec6e8;
  text-decoration: none;
  padding: 6px 12px;
  border-radius: 8px;
  background: rgba(110, 198, 232, 0.1);
  border: 1px solid rgba(110, 198, 232, 0.25);
  transition: background-color 0.2s ease;
}

.chat-link:hover {
  background: rgba(110, 198, 232, 0.18);
}

.status-meta {
  display: flex;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
  margin-top: 12px;
  font-size: 12.5px;
  color: #9a9ab0;
}

.status-meta code {
  color: #d4d4e3;
  background: rgba(255, 255, 255, 0.06);
  padding: 2px 7px;
  border-radius: 5px;
  font-size: 12px;
}

.status-meta b {
  color: #f5f5f7;
}

.amber-banner {
  margin-top: 14px;
  padding: 10px 14px;
  display: flex;
  align-items: center;
  gap: 8px;
  border-radius: 10px;
  background: rgba(251, 191, 36, 0.12);
  border: 1px solid rgba(251, 191, 36, 0.32);
  color: #fbbf24;
  font-size: 13px;
}

.muted-banner {
  margin-top: 14px;
  padding: 10px 14px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  color: #9a9ab0;
  font-size: 13px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 15px;
  font-weight: 600;
  margin-bottom: 14px;
}

.endpoint {
  font-size: 11.5px;
  font-weight: 400;
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 6px;
  padding: 2px 8px;
}

.count {
  font-size: 12.5px;
  font-weight: 400;
  color: #9a9ab0;
}

.rag-upload :deep(.el-upload) {
  width: 100%;
}

.rag-upload :deep(.el-upload-dragger) {
  width: 100%;
  background: rgba(255, 255, 255, 0.02);
  border: 1px dashed rgba(255, 255, 255, 0.16);
  border-radius: 14px;
  padding: 0;
  transition: border-color 0.2s ease, background-color 0.2s ease;
}

.rag-upload :deep(.el-upload-dragger:hover) {
  border-color: #6ec6e8;
  background: rgba(110, 198, 232, 0.05);
}

.upload-inner {
  padding: 32px 20px;
}

.upload-icon {
  font-size: 40px;
  color: #6ec6e8;
  margin-bottom: 8px;
}

.upload-text {
  font-size: 14px;
  color: #d4d4e3;
}

.upload-text em {
  color: #ff4d6d;
  font-style: normal;
  font-weight: 600;
}

.upload-hint {
  margin-top: 6px;
  font-size: 12px;
  color: #7c7c96;
}

.state {
  color: #9a9ab0;
  font-size: 13.5px;
  text-align: center;
  padding: 40px 0;
}

.table {
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  --el-table-header-bg-color: rgba(255, 255, 255, 0.04);
  --el-table-border-color: rgba(255, 255, 255, 0.08);
  --el-table-text-color: #f5f5f7;
  --el-table-header-text-color: #9a9ab0;
  --el-table-row-hover-bg-color: rgba(255, 255, 255, 0.05);
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #6b6b85;
}

.dot.ok {
  background: #4ade80;
  box-shadow: 0 0 8px rgba(74, 222, 128, 0.65);
}

.dot.warn {
  background: #fbbf24;
  box-shadow: 0 0 8px rgba(251, 191, 36, 0.65);
}

.dot.off {
  background: #6b6b85;
}
</style>
