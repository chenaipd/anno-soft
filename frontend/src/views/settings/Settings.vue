<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { getSettingsSchema } from '@/api/settings'
import type { SettingsDomain } from '@/api/settings'
import SettingsForm from './SettingsForm.vue'

const domains = ref<SettingsDomain[]>([])
const active = ref('')
const loading = ref(true)
const refreshToken = ref(0)

async function load() {
  loading.value = true
  try {
    domains.value = await getSettingsSchema()
    if (!active.value && domains.value.length > 0) {
      active.value = domains.value[0].key
    }
  } finally {
    loading.value = false
  }
}

/** 保存后刷新 schema（更新各域「待重启」标记），表单编辑态由子组件自行保持 */
async function onSaved() {
  await load()
}

/** 重置后刷新 schema 并让所有表单按最新值重新初始化 */
async function onReset() {
  await load()
  refreshToken.value++
}

onMounted(load)
</script>

<template>
  <div class="settings">
    <section class="glass-card">
      <div class="card-header">
        功能配置
        <code class="endpoint">DB 覆盖 yml · 热生效项保存即用</code>
      </div>
      <p class="card-sub">
        配置存 sys_config 表覆盖 application.yml 默认值：标「需重启」的项保存后重启后端生效，其余保存即生效。
        密钥类字段只显示掩码，留空保持原值。
      </p>

      <div v-if="loading" class="state">加载中…</div>
      <el-tabs v-else v-model="active" class="domain-tabs">
        <el-tab-pane v-for="d in domains" :key="d.key" :name="d.key">
          <template #label>
            <span class="tab-label">
              {{ d.title }}
              <span v-if="d.pendingRestart" class="pending-dot" title="有待重启生效的变更"></span>
            </span>
          </template>
          <SettingsForm :domain="d" :refresh-token="refreshToken" @saved="onSaved" @reset="onReset" />
        </el-tab-pane>
      </el-tabs>
    </section>
  </div>
</template>

<style scoped>
.settings {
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

.state {
  color: #9a9ab0;
  font-size: 14px;
  text-align: center;
  padding: 48px 0;
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.pending-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #e6a23c;
}

.domain-tabs :deep(.el-tabs__item) {
  color: #9a9ab0;
}

.domain-tabs :deep(.el-tabs__item.is-active) {
  color: #f5f5f7;
}

.domain-tabs :deep(.el-tabs__active-bar) {
  background: linear-gradient(90deg, #ff4d6d, #6ec6e8);
}

.domain-tabs :deep(.el-tabs__nav-wrap::after) {
  background: rgba(255, 255, 255, 0.08);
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