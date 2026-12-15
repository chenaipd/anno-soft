<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  listGroupMembers, listGroupProfiles, listPresets, saveGroupProfile, updateGroupMember,
} from '@/api/bot'
import type { BotPreset, GroupMember, GroupProfile } from '@/api/bot'

const items = ref<GroupProfile[]>([])
const presets = ref<BotPreset[]>([])
const loading = ref(true)

const dialogVisible = ref(false)
const editingGroupId = ref<number | null>(null)
const saving = ref(false)
const form = reactive({ groupId: 0, groupName: '', presetKey: '', relations: '', topics: '', notes: '' })

const drawerVisible = ref(false)
const drawerGroupId = ref(0)
const members = ref<GroupMember[]>([])
const membersLoading = ref(false)

const memberDialogVisible = ref(false)
const editingMember = ref<GroupMember | null>(null)
const memberForm = reactive({ persona: '', notes: '' })
const memberSaving = ref(false)

async function load() {
  loading.value = true
  try {
    items.value = await listGroupProfiles()
  } finally {
    loading.value = false
  }
}

async function loadPresets() {
  presets.value = await listPresets()
}

function openCreate() {
  editingGroupId.value = null
  Object.assign(form, { groupId: 0, groupName: '', presetKey: '', relations: '', topics: '', notes: '' })
  dialogVisible.value = true
}

function openEdit(p: GroupProfile) {
  editingGroupId.value = p.groupId
  Object.assign(form, {
    groupId: p.groupId, groupName: p.groupName ?? '', presetKey: p.presetKey ?? '',
    relations: p.relations ?? '', topics: p.topics ?? '', notes: p.notes ?? '',
  })
  dialogVisible.value = true
}

async function onSave() {
  const groupId = editingGroupId.value ?? form.groupId
  if (!groupId || groupId <= 0) {
    ElMessage.warning('请填写有效的群号')
    return
  }
  saving.value = true
  try {
    await saveGroupProfile(groupId, {
      groupName: form.groupName, presetKey: form.presetKey,
      relations: form.relations, topics: form.topics, notes: form.notes,
    })
    ElMessage.success('已保存，即时生效')
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function openMembers(p: GroupProfile) {
  drawerGroupId.value = p.groupId
  drawerVisible.value = true
  membersLoading.value = true
  try {
    members.value = await listGroupMembers(p.groupId)
  } finally {
    membersLoading.value = false
  }
}

function openMemberEdit(m: GroupMember) {
  editingMember.value = m
  Object.assign(memberForm, { persona: m.persona ?? '', notes: m.notes ?? '' })
  memberDialogVisible.value = true
}

async function onMemberSave() {
  if (!editingMember.value) return
  memberSaving.value = true
  try {
    await updateGroupMember(drawerGroupId.value, editingMember.value.memberQq, {
      persona: memberForm.persona, notes: memberForm.notes,
    })
    ElMessage.success('已保存，即时生效')
    memberDialogVisible.value = false
    members.value = await listGroupMembers(drawerGroupId.value)
  } finally {
    memberSaving.value = false
  }
}

function formatTime(iso: string | null): string {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? iso : d.toLocaleString('zh-CN', { hour12: false })
}

onMounted(() => {
  load()
  loadPresets()
})
</script>

<template>
  <div class="group-profiles">
    <section class="glass-card">
      <div class="card-header">
        群档案
        <code class="endpoint">bot_group_profile · 改完即时生效</code>
      </div>
      <p class="card-sub">
        bot 的「知道什么」：群关系/话题/备注拼进系统提示词，人格可按群覆盖；成员档案由群消息自动建档，
        persona/notes 人工补充后 bot 才「认识」这个人。
      </p>

      <div class="toolbar">
        <el-button type="primary" size="small" @click="openCreate">添加群</el-button>
        <span class="count">共 {{ items.length }} 个群</span>
      </div>

      <div v-if="loading" class="state">加载中…</div>
      <div v-else-if="items.length === 0" class="state">还没有群档案——添加一个群号开始维护</div>
      <el-table v-else :data="items" class="table">
        <el-table-column prop="groupId" label="群号" width="140" />
        <el-table-column label="群名称" min-width="140">
          <template #default="{ row }">{{ row.groupName || '—' }}</template>
        </el-table-column>
        <el-table-column label="人格预设" width="160">
          <template #default="{ row }">
            <el-tag v-if="row.presetKey" size="small" effect="plain">{{ row.presetKey }}</el-tag>
            <span v-else class="muted">默认</span>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" width="170">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button size="small" text type="primary" @click="openEdit(row as GroupProfile)">编辑</el-button>
            <el-button size="small" text @click="openMembers(row as GroupProfile)">成员</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" :title="editingGroupId == null ? '添加群档案' : `编辑群档案 ${editingGroupId}`"
      width="680px" class="profile-dialog" destroy-on-close>
      <el-form label-position="top">
        <div class="form-row">
          <el-form-item v-if="editingGroupId == null" label="群号" class="grow">
            <el-input-number v-model="form.groupId" :min="1" :controls="false" placeholder="QQ 群号" class="wide" />
          </el-form-item>
          <el-form-item label="群名称" class="grow">
            <el-input v-model="form.groupName" placeholder="仅人工辨识" />
          </el-form-item>
          <el-form-item label="人格预设（空 = 默认）" class="grow">
            <el-select v-model="form.presetKey" clearable filterable placeholder="默认人格">
              <el-option v-for="p in presets" :key="p.presetKey" :label="`${p.name}（${p.presetKey}）`"
                :value="p.presetKey" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="成员关系 / 背景故事">
          <el-input v-model="form.relations" type="textarea" :rows="4" placeholder="谁和谁是什么关系、群里的梗与历史…" />
        </el-form-item>
        <el-form-item label="常聊话题">
          <el-input v-model="form.topics" type="textarea" :rows="3" placeholder="群里常聊什么、氛围如何…" />
        </el-form-item>
        <el-form-item label="其他备注">
          <el-input v-model="form.notes" type="textarea" :rows="3" placeholder="群规、对 bot 的特殊要求、忌讳…" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="drawerVisible" :title="`群 ${drawerGroupId} 成员档案`" size="60%" class="member-drawer">
      <p class="drawer-sub">显示名/身份/最近发言由群消息自动刷新；性格与备注人工补充，bot 决策时拼进提示词。</p>
      <div v-if="membersLoading" class="state">加载中…</div>
      <div v-else-if="members.length === 0" class="state">还没有成员建档——有人在群里发言后自动出现</div>
      <el-table v-else :data="members" class="table">
        <el-table-column prop="memberQq" label="QQ" width="120" />
        <el-table-column prop="displayName" label="显示名" min-width="120" />
        <el-table-column label="身份" width="90">
          <template #default="{ row }">{{ row.role || '成员' }}</template>
        </el-table-column>
        <el-table-column label="性格 / 备注" min-width="200">
          <template #default="{ row }">
            <span class="muted">{{ [row.persona, row.notes].filter(Boolean).join('；') || '未补充' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="最近发言" width="160">
          <template #default="{ row }">{{ formatTime(row.lastSeen) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button size="small" text type="primary" @click="openMemberEdit(row as GroupMember)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-dialog v-model="memberDialogVisible" :title="`编辑成员 ${editingMember?.displayName ?? ''}`" width="560px"
      class="profile-dialog" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="性格 / 说话风格 / 关注点">
          <el-input v-model="memberForm.persona" type="textarea" :rows="5"
            placeholder="bot 认识此人的核心字段：性格、口癖、常聊话题…" />
        </el-form-item>
        <el-form-item label="其他备注">
          <el-input v-model="memberForm.notes" type="textarea" :rows="3" placeholder="忌讳、背景、与 bot 的特殊约定…" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="memberDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="memberSaving" @click="onMemberSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.group-profiles {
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

.muted {
  color: #6b6b85;
  font-size: 12px;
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

.form-row {
  display: flex;
  gap: 16px;
}

.grow {
  flex: 1;
}

.wide {
  width: 100%;
}

.drawer-sub {
  color: #9a9ab0;
  font-size: 13px;
  line-height: 1.7;
  margin: 0 0 12px;
}

:deep(.profile-dialog) {
  background: #16162a;
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 16px;
}

:deep(.profile-dialog .el-dialog__title) {
  color: #f5f5f7;
}

:deep(.profile-dialog .el-form-item__label) {
  color: #9a9ab0;
}

:deep(.profile-dialog .el-textarea__inner) {
  background: rgba(15, 15, 25, 0.6);
  box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
  color: #f5f5f7;
  font-family: inherit;
  line-height: 1.7;
}

:deep(.member-drawer) {
  background: #14142a;
}

:deep(.member-drawer .el-drawer__title) {
  color: #f5f5f7;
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