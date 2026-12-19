<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Lock, Picture } from '@element-plus/icons-vue'
import { listBotMessages } from '@/api/botLog'
import type { BotMessageLog } from '@/api/botLog'

const route = useRoute()

const filters = reactive({
  sessionType: '',
  direction: '',
  status: '',
  hasImageDesc: false,
  keyword: '',
  timeRange: null as [string, string] | null,
})

const page = ref(1)
const size = ref(20)
const total = ref(0)
const records = ref<BotMessageLog[]>([])
const loading = ref(true)

const drawerVisible = ref(false)
const activeRow = ref<BotMessageLog | null>(null)

function syncFiltersFromRoute() {
  const q = route.query
  filters.sessionType = typeof q.sessionType === 'string' ? q.sessionType : ''
  filters.direction = typeof q.direction === 'string' ? q.direction : ''
  filters.status = typeof q.status === 'string' ? q.status : ''
  filters.hasImageDesc = q.hasImageDesc === 'true'
  filters.keyword = typeof q.keyword === 'string' ? q.keyword : ''
}

async function load() {
  loading.value = true
  try {
    const res = await listBotMessages({
      page: page.value,
      size: size.value,
      sessionType: filters.sessionType || undefined,
      direction: filters.direction || undefined,
      status: filters.status || undefined,
      hasImageDesc: filters.hasImageDesc ? true : undefined,
      keyword: filters.keyword.trim() || undefined,
      startTime: filters.timeRange?.[0] || undefined,
      endTime: filters.timeRange?.[1] || undefined,
      masked: true,
    })
    records.value = res.records
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function onSearch() {
  page.value = 1
  load()
}

function onReset() {
  filters.sessionType = ''
  filters.direction = ''
  filters.status = ''
  filters.hasImageDesc = false
  filters.keyword = ''
  filters.timeRange = null
  page.value = 1
  load()
}

function openDetail(row: BotMessageLog) {
  activeRow.value = row
  drawerVisible.value = true
}

function statusTagType(status: string): 'success' | 'danger' | 'warning' | 'info' {
  if (status === 'ok') return 'success'
  if (status === 'failed') return 'danger'
  if (status === 'limited') return 'warning'
  return 'info'
}

function formatTime(iso: string | null): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

watch(
  () => route.query,
  () => {
    syncFiltersFromRoute()
    page.value = 1
    load()
  },
)

onMounted(() => {
  syncFiltersFromRoute()
  load()
})
</script>

<template>
  <div class="logs-page">
    <section class="glass-card">
      <div class="card-header">
        <div class="title-wrap">
          <span>消息审计日志</span>
          <span class="privacy-badge">
            <el-icon><Lock /></el-icon>
            默认脱敏（ID 保留后 4 位 · 屏蔽媒体直链）
          </span>
        </div>
        <code class="endpoint">GET /api/bot/messages · 纯只读</code>
      </div>

      <!-- 筛选栏 -->
      <el-form :inline="true" class="filter-bar" @submit.prevent="onSearch">
        <el-form-item label="会话">
          <el-select v-model="filters.sessionType" placeholder="全部" clearable style="width: 112px">
            <el-option label="群聊 (group)" value="group" />
            <el-option label="私聊 (private)" value="private" />
          </el-select>
        </el-form-item>

        <el-form-item label="方向">
          <el-select v-model="filters.direction" placeholder="全部" clearable style="width: 108px">
            <el-option label="入站 (in)" value="in" />
            <el-option label="出站 (out)" value="out" />
          </el-select>
        </el-form-item>

        <el-form-item label="状态">
          <el-select v-model="filters.status" placeholder="全部" clearable style="width: 120px">
            <el-option label="ok" value="ok" />
            <el-option label="failed" value="failed" />
            <el-option label="limited" value="limited" />
            <el-option label="dry_run" value="dry_run" />
          </el-select>
        </el-form-item>

        <el-form-item label="时间范围">
          <el-date-picker
            v-model="filters.timeRange"
            type="datetimerange"
            value-format="YYYY-MM-DDTHH:mm:ss"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            style="width: 310px"
          />
        </el-form-item>

        <el-form-item label="关键词">
          <el-input
            v-model="filters.keyword"
            placeholder="匹配正文或视觉描述"
            clearable
            style="width: 190px"
            @keyup.enter="onSearch"
          />
        </el-form-item>

        <el-form-item>
          <el-checkbox v-model="filters.hasImageDesc">仅含视觉转述</el-checkbox>
        </el-form-item>

        <el-form-item class="filter-actions">
          <el-button type="primary" @click="onSearch">查询</el-button>
          <el-button @click="onReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="meta-bar">
        <span>共 <b>{{ total.toLocaleString('zh-CN') }}</b> 条匹配记录</span>
      </div>

      <div v-if="loading && records.length === 0" class="state">加载中…</div>
      <div v-else-if="records.length === 0" class="state">没有符合筛选条件的日志记录</div>
      <el-table v-else v-loading="loading" element-loading-background="rgba(16, 16, 30, 0.5)" :data="records" class="table">
        <el-table-column label="时间" width="168">
          <template #default="{ row }">{{ formatTime(row.messageTime) }}</template>
        </el-table-column>
        <el-table-column label="会话" width="84">
          <template #default="{ row }">
            <el-tag size="small" effect="plain" :type="row.sessionType === 'group' ? 'primary' : 'info'">
              {{ row.sessionType === 'group' ? '群聊' : '私聊' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="方向" width="76">
          <template #default="{ row }">
            <el-tag size="small" effect="dark" :type="row.direction === 'out' ? 'success' : 'info'">
              {{ row.direction === 'out' ? '出' : '入' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" effect="dark" :type="statusTagType(row.status)">
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="会话 / 发送者（脱敏）" width="190">
          <template #default="{ row }">
            <div class="sender-cell">
              <span class="nick">{{ row.senderNickname || '机器人 / 未知' }}</span>
              <span class="masked-ids">{{ row.chatIdMasked }} · {{ row.senderIdMasked }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="消息预览" min-width="260">
          <template #default="{ row }">
            <div class="preview-cell">
              <span class="preview-text">{{ row.contentPreview || '（空消息）' }}</span>
              <el-tag v-if="row.imageDesc" size="small" effect="plain" type="primary" class="vision-badge">
                <el-icon><Picture /></el-icon>
                视觉转述
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="78" fixed="right">
          <template #default="{ row }">
            <el-button size="small" text type="primary" @click="openDetail(row as BotMessageLog)">
              详情
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager-wrap">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="load"
          @size-change="onSearch"
        />
      </div>
    </section>

    <!-- 详情抽屉 -->
    <el-drawer v-model="drawerVisible" title="消息审计详情（已脱敏）" size="520px" class="log-drawer">
      <div v-if="activeRow" class="detail-body">
        <div class="detail-grid">
          <div class="kv">
            <span class="k">记录 ID</span>
            <span class="v">{{ activeRow.id }}</span>
          </div>
          <div class="kv">
            <span class="k">OneBot 消息 ID</span>
            <span class="v">{{ activeRow.messageId ?? '—' }}</span>
          </div>
          <div class="kv">
            <span class="k">会话类型</span>
            <span class="v">{{ activeRow.sessionType }}</span>
          </div>
          <div class="kv">
            <span class="k">脱敏会话 ID</span>
            <span class="v mono">{{ activeRow.chatIdMasked }}</span>
          </div>
          <div class="kv">
            <span class="k">发送者昵称</span>
            <span class="v">{{ activeRow.senderNickname || '—' }}</span>
          </div>
          <div class="kv">
            <span class="k">脱敏发送者 ID</span>
            <span class="v mono">{{ activeRow.senderIdMasked }}</span>
          </div>
          <div class="kv">
            <span class="k">方向 / 状态</span>
            <span class="v">
              <el-tag size="small" effect="dark" :type="activeRow.direction === 'out' ? 'success' : 'info'">
                {{ activeRow.direction }}
              </el-tag>
              <el-tag size="small" effect="dark" :type="statusTagType(activeRow.status)" style="margin-left: 6px">
                {{ activeRow.status }}
              </el-tag>
            </span>
          </div>
          <div class="kv">
            <span class="k">包含媒体</span>
            <span class="v">{{ activeRow.hasMedia ? '是（原始直链已屏蔽）' : '否' }}</span>
          </div>
          <div class="kv">
            <span class="k">消息时间</span>
            <span class="v">{{ formatTime(activeRow.messageTime) }}</span>
          </div>
          <div class="kv">
            <span class="k">落库时间</span>
            <span class="v">{{ formatTime(activeRow.createTime) }}</span>
          </div>
        </div>

        <div class="detail-block">
          <div class="block-title">完整消息内容（CQ 链接与 @QQ 已脱敏）</div>
          <pre class="content-pre">{{ activeRow.content || '（空消息）' }}</pre>
        </div>

        <div v-if="activeRow.imageDesc" class="detail-block vision-block">
          <div class="block-title cyan">
            <el-icon><Picture /></el-icon>
            多模态视觉转述（image_desc）
          </div>
          <div class="vision-text">{{ activeRow.imageDesc }}</div>
        </div>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.logs-page {
  max-width: 1400px;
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

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  font-weight: 600;
}

.privacy-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  font-weight: 500;
  color: #4ade80;
  background: rgba(74, 222, 128, 0.1);
  border: 1px solid rgba(74, 222, 128, 0.25);
  border-radius: 999px;
  padding: 2px 9px;
}

.endpoint {
  font-size: 11.5px;
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 6px;
  padding: 2px 8px;
}

.filter-bar {
  padding: 14px 16px 2px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.025);
  border: 1px solid rgba(255, 255, 255, 0.06);
  margin-bottom: 14px;
}

.filter-bar :deep(.el-form-item) {
  margin-bottom: 12px;
  margin-right: 14px;
}

.filter-bar :deep(.el-form-item__label) {
  color: #9a9ab0;
  font-size: 12.5px;
}

.filter-bar :deep(.el-input__wrapper),
.filter-bar :deep(.el-select__wrapper) {
  background: rgba(15, 15, 25, 0.65);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
}

.meta-bar {
  font-size: 12.5px;
  color: #9a9ab0;
  margin-bottom: 10px;
}

.meta-bar b {
  color: #f5f5f7;
}

.state {
  color: #9a9ab0;
  font-size: 13.5px;
  text-align: center;
  padding: 48px 0;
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

.sender-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.nick {
  font-size: 12.5px;
  color: #f5f5f7;
}

.masked-ids {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  color: #7c7c96;
}

.preview-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.preview-text {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  font-size: 12.5px;
  color: #d4d4e3;
  line-height: 1.5;
  flex: 1;
}

.vision-badge {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.pager-wrap {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.pager-wrap :deep(.el-pagination) {
  --el-pagination-bg-color: rgba(255, 255, 255, 0.04);
  --el-pagination-text-color: #9a9ab0;
  --el-pagination-button-color: #d4d4e3;
  --el-pagination-hover-color: #6ec6e8;
}

/* ---------- Drawer ---------- */
:deep(.log-drawer) {
  background: #14142a;
  border-left: 1px solid rgba(255, 255, 255, 0.08);
}

:deep(.log-drawer .el-drawer__title) {
  color: #f5f5f7;
  font-weight: 600;
}

:deep(.log-drawer .el-drawer__header) {
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  margin-bottom: 16px;
  padding-bottom: 14px;
}

.detail-body {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.detail-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.kv {
  display: flex;
  flex-direction: column;
  gap: 4px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.06);
  border-radius: 10px;
  padding: 10px 12px;
}

.kv .k {
  font-size: 11px;
  color: #7c7c96;
}

.kv .v {
  font-size: 13px;
  color: #f5f5f7;
  word-break: break-all;
}

.kv .mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.detail-block {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.block-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 600;
  color: #9a9ab0;
}

.block-title.cyan {
  color: #6ec6e8;
}

.content-pre {
  margin: 0;
  padding: 14px;
  border-radius: 10px;
  background: rgba(10, 10, 20, 0.65);
  border: 1px solid rgba(255, 255, 255, 0.08);
  color: #f5f5f7;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
}

.vision-block .vision-text {
  padding: 12px 14px;
  border-radius: 10px;
  background: rgba(110, 198, 232, 0.08);
  border: 1px solid rgba(110, 198, 232, 0.25);
  color: #d4f1fc;
  font-size: 13px;
  line-height: 1.7;
}
</style>
