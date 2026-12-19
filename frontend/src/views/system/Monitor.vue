<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  getRedisGuards,
  kickOnlineSession,
  kickOnlineUser,
  listOnlineSessions,
} from '@/api/monitor'
import type { OnlineSession, RedisGuardsResult } from '@/api/monitor'

const guards = ref<RedisGuardsResult | null>(null)
const sessions = ref<OnlineSession[]>([])
const loading = ref(true)

async function load() {
  loading.value = true
  try {
    const res = await getRedisGuards()
    guards.value = res
    if (res.onlineManageEnabled) {
      sessions.value = await listOnlineSessions()
    } else {
      sessions.value = []
    }
  } finally {
    loading.value = false
  }
}

async function onKickOne(row: OnlineSession) {
  await kickOnlineSession(row.userId, row.jti)
  ElMessage.success('已踢下线该会话')
  await load()
}

async function onKickAll(userId: number) {
  await kickOnlineUser(userId)
  ElMessage.success(`已强制用户 ${userId} 全部下线`)
  await load()
}

function pct(used: number, limit: number): number {
  if (limit <= 0) return 0
  return Math.min(100, Math.round((used / limit) * 100))
}

function progressColor(used: number, limit: number): string {
  const ratio = limit <= 0 ? 0 : used / limit
  if (ratio >= 0.85) return '#ff4d6d'
  if (ratio >= 0.6) return '#fbbf24'
  return '#4ade80'
}

function fmtTime(ms: number): string {
  const d = new Date(ms)
  return Number.isNaN(d.getTime()) ? String(ms) : d.toLocaleString('zh-CN', { hour12: false })
}

onMounted(load)
</script>

<template>
  <div class="monitor-page">
    <!-- Redis 自保水位 -->
    <section class="glass-card">
      <div class="card-header">
        <div class="title-wrap">
          <span class="dot" :class="guards?.redisAvailable ? 'ok' : 'warn'"></span>
          <span>Redis 自保配额水位</span>
          <el-tag size="small" effect="dark" :type="guards?.redisAvailable ? 'success' : 'warning'">
            {{ guards?.redisAvailable ? `已连接 · 扫描 ${guards.scannedKeys} 键` : '不可用' }}
          </el-tag>
        </div>
        <div class="header-right">
          <code class="endpoint">GET /api/bot/redis-guards · SCAN 只读</code>
          <el-button size="small" :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        </div>
      </div>

      <div v-if="guards" class="limits-strip">
        <span class="limit-pill">群分钟限流 <b>{{ guards.limits.repliesPerMinute }}</b>/min</span>
        <span class="limit-pill">群冷却 <b>{{ guards.limits.cooldownSeconds }}</b>s</span>
        <span class="limit-pill">群日配额 <b>{{ guards.limits.dailyQuota }}</b>/天</span>
        <span class="limit-pill">生图日上限 <b>{{ guards.limits.imagegenDailyLimit }}</b>/天</span>
        <span class="limit-pill">音卡日上限 <b>{{ guards.limits.musicDailyLimit }}</b>/天</span>
        <span class="limit-pill">私聊限流 <b>{{ guards.limits.privateRateLimitPerMinute }}</b>/min</span>
      </div>

      <h3 class="section-sub">群聊自保状态（ID 已脱敏）</h3>
      <div v-if="loading && !guards" class="state">加载中…</div>
      <div v-else-if="!guards?.groups.length" class="state">
        当前无活跃群限流 / 配额键（机器人发言后将实时出现 Redis 计数器与 TTL）
      </div>
      <el-table v-else :data="guards.groups" class="table">
        <el-table-column prop="groupIdMasked" label="脱敏群号" width="120" />
        <el-table-column label="分钟限流" width="150">
          <template #default="{ row }">
            <div class="cell-stack">
              <span>{{ row.minuteCount }} / {{ guards.limits.repliesPerMinute }}</span>
              <span class="muted">TTL {{ row.minuteTtlSeconds }}s</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="冷却剩余" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.cooldownTtlSeconds > 0" size="small" type="warning" effect="dark">
              {{ row.cooldownTtlSeconds }}s
            </el-tag>
            <span v-else class="muted">空闲</span>
          </template>
        </el-table-column>
        <el-table-column label="今日发言配额" min-width="210">
          <template #default="{ row }">
            <div class="quota-cell">
              <el-progress
                :percentage="pct(row.dailyQuotaUsed, guards.limits.dailyQuota)"
                :color="progressColor(row.dailyQuotaUsed, guards.limits.dailyQuota)"
                :stroke-width="8"
                :show-text="false"
                style="flex: 1"
              />
              <span class="quota-text">
                {{ row.dailyQuotaUsed }} / {{ guards.limits.dailyQuota }}
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="生图今日" width="110">
          <template #default="{ row }">
            {{ row.imagegenUsed }} / {{ guards.limits.imagegenDailyLimit }}
          </template>
        </el-table-column>
        <el-table-column label="音卡今日" width="110">
          <template #default="{ row }">
            {{ row.musicUsed }} / {{ guards.limits.musicDailyLimit }}
          </template>
        </el-table-column>
        <el-table-column label="节流窗口 TTL" width="140">
          <template #default="{ row }">
            <span class="muted">闲聊 {{ row.chatterWindowTtlSeconds }}s · 主动 {{ row.proactiveCooldownTtlSeconds }}s</span>
          </template>
        </el-table-column>
      </el-table>

      <h3 class="section-sub" style="margin-top: 22px">私聊分钟限流（ID 已脱敏）</h3>
      <div v-if="!guards?.privateLimits.length" class="state-sm">当前无活跃私聊限流键</div>
      <el-table v-else :data="guards.privateLimits" class="table">
        <el-table-column prop="userIdMasked" label="脱敏用户 ID" width="150" />
        <el-table-column label="当前分钟计数" min-width="200">
          <template #default="{ row }">
            {{ row.minuteCount }} / {{ guards.limits.privateRateLimitPerMinute }}
          </template>
        </el-table-column>
        <el-table-column label="剩余 TTL" width="120">
          <template #default="{ row }">{{ row.minuteTtlSeconds }}s</template>
        </el-table-column>
      </el-table>
    </section>

    <!-- 在线会话管理 -->
    <section class="glass-card">
      <div class="card-header">
        <div class="title-wrap">
          <span class="dot" :class="guards?.onlineManageEnabled ? 'ok' : ''"></span>
          <span>在线会话管理</span>
        </div>
        <code class="endpoint">/api/online</code>
      </div>

      <div v-if="guards && !guards.onlineManageEnabled" class="info-banner">
        当前默认未开启 <code>anno.auth.online-manage=true</code>（保持安全演示默认值，避免改动现有登录态策略）。
        开启并重启后端后，此面板将自动对接 <code>OnlineController</code> 展示在线会话与强制下线操作。
      </div>
      <div v-else-if="sessions.length === 0" class="state">暂无在线会话记录</div>
      <el-table v-else :data="sessions" class="table">
        <el-table-column prop="userId" label="用户 ID" width="100" />
        <el-table-column prop="username" label="用户名" width="140" />
        <el-table-column prop="jti" label="会话 JTI" min-width="220" show-overflow-tooltip />
        <el-table-column label="登录时间" width="180">
          <template #default="{ row }">{{ fmtTime(row.loginTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-popconfirm title="强制下线该条会话？" @confirm="onKickOne(row as OnlineSession)">
              <template #reference>
                <el-button size="small" text type="warning">踢出此会话</el-button>
              </template>
            </el-popconfirm>
            <el-popconfirm title="强制该用户全部下线？" @confirm="onKickAll((row as OnlineSession).userId)">
              <template #reference>
                <el-button size="small" text type="danger">全部下线</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </section>
  </div>
</template>

<style scoped>
.monitor-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 1320px;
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
  margin-bottom: 14px;
}

.title-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  font-weight: 600;
}

.header-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.endpoint {
  font-size: 11.5px;
  color: #6b6b85;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 6px;
  padding: 2px 8px;
}

.limits-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 18px;
}

.limit-pill {
  font-size: 12px;
  color: #9a9ab0;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 8px;
  padding: 5px 10px;
}

.limit-pill b {
  color: #6ec6e8;
}

.section-sub {
  font-size: 13px;
  font-weight: 600;
  color: #d4d4e3;
  margin-bottom: 10px;
}

.state {
  color: #9a9ab0;
  font-size: 13px;
  text-align: center;
  padding: 32px 0;
}

.state-sm {
  color: #7c7c96;
  font-size: 12.5px;
  padding: 14px 0;
}

.info-banner {
  padding: 14px 16px;
  border-radius: 10px;
  background: rgba(110, 198, 232, 0.07);
  border: 1px solid rgba(110, 198, 232, 0.22);
  color: #b7d7e6;
  font-size: 13px;
  line-height: 1.7;
}

.info-banner code {
  color: #6ec6e8;
  background: rgba(255, 255, 255, 0.06);
  padding: 1px 6px;
  border-radius: 4px;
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

.cell-stack {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.muted {
  color: #7c7c96;
  font-size: 11.5px;
}

.quota-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.quota-text {
  font-size: 12px;
  color: #d4d4e3;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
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
</style>
