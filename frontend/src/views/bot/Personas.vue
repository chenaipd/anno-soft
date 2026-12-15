<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { createPreset, deletePreset, listPresets, updatePreset } from '@/api/bot'
import type { BotPreset } from '@/api/bot'

const items = ref<BotPreset[]>([])
const loading = ref(true)

const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const form = reactive({ presetKey: '', name: '', systemPrompt: '', enabled: true })

async function load() {
  loading.value = true
  try {
    items.value = await listPresets()
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, { presetKey: '', name: '', systemPrompt: '', enabled: true })
  dialogVisible.value = true
}

function openEdit(p: BotPreset) {
  editingId.value = p.id
  Object.assign(form, { presetKey: p.presetKey, name: p.name, systemPrompt: p.systemPrompt, enabled: p.enabled })
  dialogVisible.value = true
}

async function onSave() {
  if (!form.presetKey.trim() || !form.name.trim() || !form.systemPrompt.trim()) {
    ElMessage.warning('预设键、名称、系统提示词都不能为空')
    return
  }
  saving.value = true
  try {
    const data = { presetKey: form.presetKey.trim(), name: form.name.trim(), systemPrompt: form.systemPrompt, enabled: form.enabled }
    if (editingId.value == null) {
      await createPreset(data)
      ElMessage.success('已创建，即时生效')
    } else {
      await updatePreset(editingId.value, data)
      ElMessage.success('已保存，即时生效')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function onToggleEnabled(p: BotPreset, enabled: boolean) {
  try {
    await updatePreset(p.id, { presetKey: p.presetKey, name: p.name, systemPrompt: p.systemPrompt, enabled })
    ElMessage.success(enabled ? '已启用' : '已停用（回退内置默认人设）')
  } finally {
    await load()
  }
}

async function onDelete(p: BotPreset) {
  await deletePreset(p.id)
  ElMessage.success('已删除')
  await load()
}

function formatTime(iso: string): string {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

onMounted(load)
</script>

<template>
  <div class="personas">
    <section class="glass-card">
      <div class="card-header">
        人格预设
        <code class="endpoint">bot_ai_preset · 改完即时生效</code>
      </div>
      <p class="card-sub">
        bot 的「怎么说」：系统提示词按 preset_key 取用，群档案可按群覆盖；停用后回退代码内置默认人设。
        能力标记（[STICKER]/[VOICE]/[DRAW]）由代码拼装，不必写进提示词。
      </p>

      <div class="toolbar">
        <el-button type="primary" size="small" @click="openCreate">新建预设</el-button>
        <span class="count">共 {{ items.length }} 个</span>
      </div>

      <div v-if="loading" class="state">加载中…</div>
      <div v-else-if="items.length === 0" class="state">还没有预设——新建一个，或在群里用默认人设</div>
      <el-table v-else :data="items" class="table">
        <el-table-column prop="presetKey" label="预设键" width="160" />
        <el-table-column prop="name" label="名称" width="160" />
        <el-table-column label="提示词预览" min-width="240">
          <template #default="{ row }">
            <span class="prompt-preview">{{ row.systemPrompt }}</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="90">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled" @change="(v: string | number | boolean) => onToggleEnabled(row as BotPreset, Boolean(v))" />
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button size="small" text type="primary" @click="openEdit(row as BotPreset)">编辑</el-button>
            <el-popconfirm :title="`删除预设 ${row.presetKey}？引用它的群将回退默认人设`" confirm-button-text="删除"
              cancel-button-text="取消" confirm-button-type="danger" width="260" @confirm="onDelete(row as BotPreset)">
              <template #reference>
                <el-button size="small" text type="danger">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" :title="editingId == null ? '新建人格预设' : '编辑人格预设'" width="720px"
      class="preset-dialog" destroy-on-close>
      <el-form label-position="top">
        <div class="form-row">
          <el-form-item label="预设键（preset_key）" class="grow">
            <el-input v-model="form.presetKey" placeholder="如 qq_bot_group，群档案按它引用" />
          </el-form-item>
          <el-form-item label="名称" class="grow">
            <el-input v-model="form.name" placeholder="仅人工辨识" />
          </el-form-item>
          <el-form-item label="启用">
            <el-switch v-model="form.enabled" />
          </el-form-item>
        </div>
        <el-form-item label="系统提示词">
          <el-input v-model="form.systemPrompt" type="textarea" :rows="16" placeholder="人格设定、说话风格、行为准则…" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.personas {
  max-width: 1200px;
  margin: 0 auto;
  width: 100%;
}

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
}

.count {
  color: #9a9ab0;
  font-size: 13px;
}

.state {
  color: #9a9ab0;
  font-size: 14px;
  text-align: center;
  padding: 48px 0;
}

.table {
  margin-top: 14px;
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  --el-table-header-bg-color: rgba(255, 255, 255, 0.04);
  --el-table-border-color: rgba(255, 255, 255, 0.08);
  --el-table-text-color: #f5f5f7;
  --el-table-header-text-color: #9a9ab0;
  --el-table-row-hover-bg-color: rgba(255, 255, 255, 0.05);
}

.prompt-preview {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  color: #9a9ab0;
  font-size: 12px;
  line-height: 1.6;
}

.form-row {
  display: flex;
  gap: 16px;
}

.grow {
  flex: 1;
}

:deep(.preset-dialog) {
  background: #16162a;
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 16px;
}

:deep(.preset-dialog .el-dialog__title) {
  color: #f5f5f7;
}

:deep(.preset-dialog .el-form-item__label) {
  color: #9a9ab0;
}

:deep(.preset-dialog .el-textarea__inner) {
  background: rgba(15, 15, 25, 0.6);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
  color: #f5f5f7;
  font-family: inherit;
  line-height: 1.7;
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