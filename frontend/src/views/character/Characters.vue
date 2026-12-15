<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Anon from './Anon.vue'
import Soyo from './Soyo.vue'
import Hotaru from './Hotaru.vue'

const chars = [
  { id: 'anon', name: '千早爱音', color: '#ff8fab', comp: Anon },
  { id: 'soyo', name: '长崎素世', color: '#a5e8f5', comp: Soyo },
  { id: 'hotaru', name: '汐见萤', color: '#99ff99', comp: Hotaru },
]

const route = useRoute()
const router = useRouter()

function normalize(v: unknown): string {
  return chars.some(c => c.id === v) ? (v as string) : 'anon'
}

const active = ref(normalize(route.query.c))
watch(() => route.query.c, v => {
  active.value = normalize(v)
})

const current = computed(() => chars.find(c => c.id === active.value) ?? chars[0])

function select(id: string) {
  if (id === active.value) return
  active.value = id
  router.replace({ query: { c: id } })
  document.querySelector('.el-main')?.scrollTo({ top: 0 })
}
</script>

<template>
  <div class="characters">
    <div class="selector">
      <button v-for="c in chars" :key="c.id" type="button" class="char-btn"
        :class="{ active: active === c.id }" :style="{ '--c': c.color }" @click="select(c.id)">
        {{ c.name }}
      </button>
    </div>
    <component :is="current.comp" :key="current.id" />
  </div>
</template>

<style scoped>
.characters {
  width: 100%;
}

.selector {
  position: sticky;
  top: 0;
  z-index: 30;
  display: flex;
  gap: 10px;
  padding: 10px 12px;
  margin-bottom: 8px;
  background: rgba(16, 16, 24, 0.85);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 14px;
  backdrop-filter: blur(12px);
}

.char-btn {
  padding: 8px 22px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
  color: #9a9ab0;
  font-size: 14px;
  cursor: pointer;
  transition: color 0.2s ease, border-color 0.2s ease, background 0.2s ease, box-shadow 0.2s ease;
}

.char-btn:hover {
  color: #f5f5f7;
  border-color: var(--c);
}

.char-btn.active {
  color: #f5f5f7;
  border-color: var(--c);
  background: rgba(255, 255, 255, 0.06);
  box-shadow: 0 0 14px color-mix(in srgb, var(--c) 35%, transparent), inset 0 0 8px color-mix(in srgb, var(--c) 12%, transparent);
}

/* 嵌入布局后展示页自带的顶部导航与布局顶栏重复，隐藏 */
.characters :deep(.showcase-page > .nav) {
  display: none;
}
</style>