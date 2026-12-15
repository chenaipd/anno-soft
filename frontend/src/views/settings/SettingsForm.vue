<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { resetSettings, saveSettings } from '@/api/settings'
import type { SettingsDomain, SettingsField } from '@/api/settings'

const props = defineProps<{
  domain: SettingsDomain
  /** 父组件重置后递增，触发表单按最新 schema 重新初始化 */
  refreshToken: number
}>()

const emit = defineEmits<{
  saved: []
  reset: []
}>()

// 动态 schema 表单：字段类型由后端元数据决定，值类型随之动态，any 是这里的合理选择
// eslint-disable-next-line @typescript-eslint/no-explicit-any
const form = reactive<Record<string, any>>({})
const saving = ref(false)

function init() {
  for (const f of props.domain.fields) {
    if (f.secret) {
      form[f.name] = '' // 密钥永不回填明文，留空 = 保持原值
    } else if (f.type === 'LIST_TEXT' || f.type === 'LIST_LONG') {
      form[f.name] = Array.isArray(f.value) ? [...(f.value as unknown[])] : []
    } else {
      form[f.name] = f.value ?? (f.type === 'BOOL' ? false : '')
    }
  }
}

onMounted(init)
watch(() => props.refreshToken, init)

function secretPlaceholder(f: SettingsField): string {
  return f.value ? '已配置，留空保持不变' : '未配置（走 yml / 环境变量）'
}

async function onSave() {
  saving.value = true
  try {
    const values: Record<string, unknown> = {}
    for (const f of props.domain.fields) {
      if (f.secret) {
        if (form[f.name]) values[f.name] = form[f.name]
      } else {
        values[f.name] = form[f.name]
      }
    }
    const result = await saveSettings(props.domain.key, values)
    if (result.restartFields.length > 0) {
      ElMessage.warning(`已保存，${result.restartFields.length} 项需重启生效：${result.restartFields.join('、')}`)
    } else {
      ElMessage.success(result.hotFields > 0 ? `已保存，${result.hotFields} 项已热生效` : '已保存')
    }
    emit('saved')
  } finally {
    saving.value = false
  }
}

async function onReset() {
  saving.value = true
  try {
    const result = await resetSettings(props.domain.key)
    ElMessage.success(result.restartFields.length > 0
      ? `已恢复 yml 默认，${result.restartFields.length} 项需重启生效`
      : '已恢复 yml 默认')
    emit('reset')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="settings-form">
    <p class="domain-desc">{{ domain.description }}</p>
    <el-alert v-if="domain.pendingRestart" type="warning" :closable="false" show-icon
      title="有「需重启」项与当前运行值不一致，重启后端后生效" class="pending-alert" />

    <div class="field-grid">
      <div v-for="f in domain.fields" :key="f.name" class="field">
        <div class="field-label">
          <span>{{ f.label }}</span>
          <el-tag v-if="f.restart" size="small" type="warning" effect="plain">需重启</el-tag>
        </div>

        <el-switch v-if="f.type === 'BOOL'" v-model="form[f.name]" />
        <el-input-number v-else-if="f.type === 'INT' || f.type === 'LONG'" v-model="form[f.name]"
          :min="f.min ?? undefined" :max="f.max ?? undefined" :step="1" controls-position="right" class="num" />
        <el-input-number v-else-if="f.type === 'DECIMAL'" v-model="form[f.name]"
          :min="f.min ?? undefined" :max="f.max ?? undefined" :step="0.05" :precision="2"
          controls-position="right" class="num" />
        <el-select v-else-if="f.type === 'ENUM'" v-model="form[f.name]" class="control">
          <el-option v-for="opt in f.options" :key="opt" :label="opt" :value="opt" />
        </el-select>
        <el-select v-else-if="f.type === 'LIST_TEXT' || f.type === 'LIST_LONG'" v-model="form[f.name]"
          multiple filterable allow-create default-first-option :reserve-keyword="false"
          placeholder="输入后回车添加" class="control" />
        <el-input v-else-if="f.type === 'SECRET'" v-model="form[f.name]" type="password" show-password
          :placeholder="secretPlaceholder(f)" class="control" />
        <el-input v-else v-model="form[f.name]" class="control" />

        <div v-if="f.description" class="field-desc">{{ f.description }}</div>
      </div>
    </div>

    <div class="actions">
      <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      <el-popconfirm title="放弃本域 DB 覆盖，恢复 yml 默认值？" confirm-button-text="恢复默认"
        cancel-button-text="取消" width="240" @confirm="onReset">
        <template #reference>
          <el-button :loading="saving" plain>恢复默认</el-button>
        </template>
      </el-popconfirm>
    </div>
  </div>
</template>

<style scoped>
.domain-desc {
  color: #9a9ab0;
  font-size: 13px;
  line-height: 1.7;
  margin: 4px 0 14px;
}

.pending-alert {
  margin-bottom: 14px;
}

.field-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px 28px;
}

@media (max-width: 900px) {
  .field-grid {
    grid-template-columns: 1fr;
  }
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px 14px;
  background: rgba(255, 255, 255, 0.02);
  border: 1px solid rgba(255, 255, 255, 0.06);
  border-radius: 12px;
}

.field-label {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  font-weight: 500;
  color: #f5f5f7;
}

.field-desc {
  color: #6b6b85;
  font-size: 12px;
  line-height: 1.6;
}

.control {
  width: 100%;
}

.num {
  width: 180px;
}

.actions {
  display: flex;
  gap: 12px;
  margin-top: 20px;
}

/* 暗色玻璃拟态下的输入控件 */
.field :deep(.el-input__wrapper),
.field :deep(.el-select__wrapper),
.field :deep(.el-input-number .el-input__wrapper) {
  background: rgba(15, 15, 25, 0.5);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
}

.field :deep(.el-input__inner),
.field :deep(.el-select__placeholder) {
  color: #f5f5f7;
}
</style>