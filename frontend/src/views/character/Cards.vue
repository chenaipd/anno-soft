<script setup lang="ts">
// 卡牌图鉴页：仿 bdon.moe/cards（Moenotes），成员卡 + 支援卡的卡面展示。
// 只做卡面浏览与放大，不含能力参数、技能、养成材料等数据。
// 数据与素材见同目录 cards.ts 与 src/assets/cards/；版权口径与图鉴主页一致。
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { galleryBands, bandIcon, bandLogoWhite } from './gallery'
import {
  memberCards,
  supportCards,
  memberCardArt,
  supportCardArt,
  memberCardFull,
  supportCardFull,
  type MemberCardItem,
  type SupportCardItem,
} from './cards'

type TabKey = 'member' | 'support'
const tab = ref<TabKey>('member')

// 稀有度筛选：null = 全部；4 视为 SSR 档（含成员卡生日 rarity 20 与支援卡 rarity 10）
const rarityFilter = ref<number | null>(null)
const rarityOptions = [
  { value: 4, label: 'SSR', cls: 'f-ssr' },
  { value: 3, label: 'SR', cls: 'f-gold' },
  { value: 2, label: 'R', cls: 'f-silver' },
]
const matchRarity = (r: number) =>
  rarityFilter.value === null ||
  (rarityFilter.value === 4 ? r >= 4 : rarityFilter.value === r)
const rarityCount = (value: number) => {
  const pool = tab.value === 'member' ? memberCards : supportCards
  return pool.filter((c) => (value === 4 ? c.rarity >= 4 : c.rarity === value)).length
}

const memberSections = computed(() =>
  galleryBands.map((band) => ({
    band,
    cards: memberCards.filter((c) => c.bandId === band.id && matchRarity(c.rarity)),
  })),
)
const supportSections = computed(() =>
  galleryBands.map((band) => ({
    band,
    cards: supportCards.filter((c) => c.bandId === band.id && matchRarity(c.rarity)),
  })),
)
const counts = computed(() => ({ member: memberCards.length, support: supportCards.length }))

// lightbox 当前展示的卡（两类共用一个浮层）
const activeMember = ref<MemberCardItem | null>(null)
const activeSupport = ref<SupportCardItem | null>(null)
const active = computed(() => activeMember.value ?? activeSupport.value)
const activeSubtitle = computed(() =>
  activeMember.value
    ? `${activeMember.value.characterName} · ${activeMember.value.bandName}`
    : (activeSupport.value?.bandName ?? ''),
)
const activeColor = computed(() => {
  if (activeMember.value) return activeMember.value.characterColor
  const s = activeSupport.value
  return s ? galleryBands.find((b) => b.id === s.bandId)?.color : undefined
})

// 放大浮层：默认拉 CDN 高清原图，加载失败回退本地缩略图
const fullLoading = ref(false)
const fallbackToLocal = ref(false)
const activeArtSrc = computed(() => {
  if (activeMember.value) {
    return fallbackToLocal.value ? memberCardArt(activeMember.value) : memberCardFull(activeMember.value)
  }
  if (activeSupport.value) {
    return fallbackToLocal.value
      ? supportCardArt(activeSupport.value)
      : supportCardFull(activeSupport.value)
  }
  return ''
})
const onArtLoad = () => {
  fullLoading.value = false
}
const onArtError = () => {
  fallbackToLocal.value = true
  fullLoading.value = false
}

const openMember = (c: MemberCardItem) => {
  activeSupport.value = null
  activeMember.value = c
}
const openSupport = (c: SupportCardItem) => {
  activeMember.value = null
  activeSupport.value = c
}
const close = () => {
  activeMember.value = null
  activeSupport.value = null
}

const rarityLabel = (r: number) => (r >= 4 ? 'SSR' : r === 3 ? 'SR' : 'R')
const frameClass = (r: number) => (r >= 4 ? 'frame-ssr' : r === 3 ? 'frame-gold' : 'frame-silver')

const onKeydown = (e: KeyboardEvent) => {
  if (e.key === 'Escape') close()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  document.body.style.overflow = ''
})

// 浮层打开时锁住背景滚动，并重置高清图加载状态
watch(active, (v) => {
  fallbackToLocal.value = false
  fullLoading.value = !!v
  document.body.style.overflow = v ? 'hidden' : ''
})
</script>

<template>
  <div class="cards-page">
    <!-- 全页背景：五团色极光星野（共享组件） -->
    <PageBg :colors="galleryBands.map((b) => b.color)" />

    <header class="nav">
      <RouterLink to="/" class="brand-link">← 返回主页</RouterLink>
      <div class="nav-brand">Anno<span>Soft</span></div>
    </header>

    <section class="hero">
      <p class="kicker">BANG DREAM! · CARD GALLERY</p>
      <h1 class="title">卡牌图鉴</h1>
      <p class="sub">
        定格指尖轻触的心动瞬间——光影流转间，少女们在舞台之上绽放出最耀眼的身姿，每一次特训与蜕变都是青春最动人的注脚。
      </p>
    </section>

    <main class="content">
      <!-- 成员卡 / 支援卡 切换 -->
      <div class="tabs">
        <button class="tab" :class="{ on: tab === 'member' }" type="button" @click="tab = 'member'">
          成员卡 · {{ counts.member }}
        </button>
        <button class="tab" :class="{ on: tab === 'support' }" type="button" @click="tab = 'support'">
          支援卡 · {{ counts.support }}
        </button>
      </div>

      <!-- 稀有度筛选 -->
      <div class="filters">
        <button
          class="filter-pill"
          :class="{ on: rarityFilter === null }"
          type="button"
          @click="rarityFilter = null"
        >
          全部
        </button>
        <button
          v-for="o in rarityOptions"
          :key="o.value"
          class="filter-pill"
          :class="[o.cls, { on: rarityFilter === o.value }]"
          type="button"
          @click="rarityFilter = rarityFilter === o.value ? null : o.value"
        >
          {{ o.label }} · {{ rarityCount(o.value) }}
        </button>
      </div>

      <template v-if="tab === 'member'">
        <section
          v-for="s in memberSections"
          :key="`m-${s.band.id}`"
          v-show="s.cards.length"
          class="band"
          :style="{ '--band': s.band.color }"
        >
          <div class="band-head">
            <img class="band-icon" :src="bandIcon(s.band.id)" alt="" aria-hidden="true" />
            <img class="band-logo" :src="bandLogoWhite(s.band.id)" :alt="s.band.name" />
            <span class="band-count">{{ s.cards.length }} 张</span>
          </div>
          <div class="grid">
            <button
              v-for="c in s.cards"
              :key="c.id"
              class="card-frame"
              :class="frameClass(c.rarity)"
              type="button"
              @click="openMember(c)"
            >
              <span class="card-inner" :style="{ '--c': c.characterColor }">
                <img class="art" :src="memberCardArt(c)" :alt="c.title" loading="lazy" decoding="async" />
                <span class="rarity">{{ rarityLabel(c.rarity) }}</span>
                <span class="card-meta">
                  <span class="card-title">{{ c.title }}</span>
                  <span class="card-sub" :style="{ color: c.characterColor }">{{ c.characterName }}</span>
                </span>
              </span>
            </button>
          </div>
        </section>
      </template>

      <template v-else>
        <section
          v-for="s in supportSections"
          :key="`s-${s.band.id}`"
          v-show="s.cards.length"
          class="band"
          :style="{ '--band': s.band.color }"
        >
          <div class="band-head">
            <img class="band-icon" :src="bandIcon(s.band.id)" alt="" aria-hidden="true" />
            <img class="band-logo" :src="bandLogoWhite(s.band.id)" :alt="s.band.name" />
            <span class="band-count">{{ s.cards.length }} 张</span>
          </div>
          <div class="grid">
            <button
              v-for="c in s.cards"
              :key="c.id"
              class="card-frame"
              :class="frameClass(c.rarity)"
              type="button"
              @click="openSupport(c)"
            >
              <span class="card-inner" :style="{ '--c': s.band.color }">
                <img class="art" :src="supportCardArt(c)" :alt="c.title" loading="lazy" decoding="async" />
                <span class="rarity">{{ rarityLabel(c.rarity) }}</span>
                <span class="card-meta">
                  <span class="card-title">{{ c.title }}</span>
                  <span class="card-sub" :style="{ color: s.band.color }">{{ c.bandName }}</span>
                </span>
              </span>
            </button>
          </div>
        </section>
      </template>
    </main>

    <footer class="footer">
      <p>
        资料与卡面素材来自 bdon.moe（Moenotes）· 素材版权归 Bushiroad / Craft Egg / Ishimori · 仅作学习演示用途
      </p>
    </footer>

    <!-- 卡面放大浮层 -->
    <Teleport to="body">
      <Transition name="fade">
        <div v-if="active" class="lightbox" @click.self="close">
          <figure class="lightbox-body" :style="{ '--c': activeColor }">
            <button class="lightbox-close" type="button" aria-label="关闭" @click="close">×</button>
            <div class="lightbox-art-wrap">
              <span v-if="fullLoading" class="spinner" aria-hidden="true"></span>
              <img
                class="lightbox-art"
                :class="{ 'is-loading': fullLoading }"
                :src="activeArtSrc"
                :alt="active.title"
                @load="onArtLoad"
                @error="onArtError"
              />
            </div>
            <figcaption class="lightbox-meta">
              <span class="lb-rarity">{{ rarityLabel(active.rarity) }}</span>
              <span class="lb-title">{{ active.title }}</span>
              <span class="lb-sub">{{ activeSubtitle }}</span>
            </figcaption>
          </figure>
        </div>
      </Transition>
    </Teleport>
  </div>
</template>

<style scoped>
.cards-page {
  min-height: 100vh;
  /* 不能设不透明背景：会盖住 PageBg 的 fixed 全页背景层 */
  color: #f5f5f7;
  overflow-x: hidden;
  font-family: 'Helvetica Neue', Helvetica, 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei',
    sans-serif;
}

/* ---------- 顶部导航 ---------- */
.nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 22px clamp(20px, 6vw, 72px) 0;
}

.brand-link {
  color: rgba(245, 245, 247, 0.72);
  text-decoration: none;
  font-size: 14px;
  letter-spacing: 0.08em;
  transition: color 0.2s ease;
}

.brand-link:hover {
  color: #f5f5f7;
}

.nav-brand {
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.nav-brand span {
  color: #6ec6e8;
}

/* ---------- 标题区 ---------- */
.hero {
  max-width: 1080px;
  margin: 0 auto;
  padding: 64px clamp(20px, 6vw, 72px) 12px;
}

.kicker {
  font-size: 12px;
  letter-spacing: 0.42em;
  color: #6ec6e8;
  margin-bottom: 14px;
}

.title {
  font-size: clamp(34px, 5vw, 52px);
  font-weight: 800;
  letter-spacing: 0.04em;
  margin: 0 0 14px;
}

.sub {
  max-width: 640px;
  color: rgba(245, 245, 247, 0.66);
  font-size: 14px;
  line-height: 1.9;
}

/* ---------- 内容区 ---------- */
.content {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0 clamp(20px, 6vw, 72px) 40px;
}

.tabs {
  display: inline-flex;
  gap: 8px;
  padding: 5px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.1);
  margin: 18px 0 8px;
}

.tab {
  padding: 8px 22px;
  border-radius: 999px;
  border: none;
  background: transparent;
  color: rgba(245, 245, 247, 0.62);
  font-size: 14px;
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: background 0.2s ease, color 0.2s ease;
}

.tab.on {
  background: rgba(110, 198, 232, 0.18);
  color: #f5f5f7;
}

/* ---------- 稀有度筛选 ---------- */
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 4px;
}

.filter-pill {
  padding: 5px 14px;
  border-radius: 999px;
  border: 1px solid rgba(255, 255, 255, 0.14);
  background: rgba(255, 255, 255, 0.04);
  color: rgba(245, 245, 247, 0.62);
  font-size: 12px;
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: background 0.2s ease, color 0.2s ease, border-color 0.2s ease;
}

.filter-pill.on {
  color: #f5f5f7;
  border-color: rgba(110, 198, 232, 0.55);
  background: rgba(110, 198, 232, 0.16);
}

.filter-pill.f-ssr.on {
  border-color: rgba(201, 183, 255, 0.6);
  background: rgba(201, 183, 255, 0.16);
}

.filter-pill.f-gold.on {
  border-color: rgba(244, 214, 122, 0.6);
  background: rgba(244, 214, 122, 0.14);
}

.filter-pill.f-silver.on {
  border-color: rgba(154, 163, 178, 0.6);
  background: rgba(154, 163, 178, 0.14);
}

.band {
  margin-top: 44px;
  padding: 24px 24px 28px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-top: 2px solid color-mix(in srgb, var(--band) 65%, transparent);
}

.band-head {
  display: flex;
  align-items: center;
  gap: 14px;
}

.band-icon {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.08);
  padding: 5px;
}

.band-logo {
  height: 30px;
  width: auto;
}

.band-count {
  margin-left: auto;
  font-size: 12px;
  color: rgba(245, 245, 247, 0.5);
  letter-spacing: 0.08em;
}

/* ---------- 卡片网格 ---------- */
.grid {
  margin-top: 20px;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 16px;
}

/* 稀有度框：外层渐变描边 + 内层深底 */
.card-frame {
  position: relative;
  display: block;
  padding: 2px;
  border: none;
  border-radius: 14px;
  cursor: pointer;
  transition: transform 0.25s ease, box-shadow 0.25s ease;
}

.card-frame:hover {
  transform: translateY(-4px);
}

.frame-silver {
  background: linear-gradient(160deg, #9aa3b2, #4d5563);
}

.frame-gold {
  background: linear-gradient(160deg, #f4d67a, #a8761f);
}

.frame-ssr {
  background: linear-gradient(135deg, #ffd9e8, #c9b7ff, #9be8ff, #ffe9b8);
}

.card-frame:hover.frame-silver { box-shadow: 0 14px 30px -12px rgba(154, 163, 178, 0.5); }
.card-frame:hover.frame-gold { box-shadow: 0 14px 30px -12px rgba(244, 214, 122, 0.55); }
.card-frame:hover.frame-ssr { box-shadow: 0 14px 30px -12px rgba(201, 183, 255, 0.6); }

.card-inner {
  position: relative;
  display: block;
  border-radius: 12px;
  overflow: hidden;
  background: rgba(11, 11, 20, 0.6);
  aspect-ratio: 3 / 4;
}

.card-inner .art {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.rarity {
  position: absolute;
  top: 8px;
  right: 8px;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.06em;
  color: #101018;
  background: rgba(245, 245, 247, 0.85);
  backdrop-filter: blur(4px);
}

.card-meta {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 30px 10px 9px;
  background: linear-gradient(180deg, transparent, rgba(8, 8, 14, 0.9) 60%);
}

.card-title {
  font-size: 12px;
  line-height: 1.45;
  color: rgba(245, 245, 247, 0.92);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.card-sub {
  font-size: 11px;
  font-weight: 600;
}

/* ---------- 页脚 ---------- */
.footer {
  max-width: 1080px;
  margin: 0 auto;
  padding: 8px clamp(20px, 6vw, 72px) 36px;
}

.footer p {
  font-size: 12px;
  color: rgba(245, 245, 247, 0.38);
  line-height: 1.8;
}

/* ---------- 卡面放大浮层 ---------- */
.lightbox {
  position: fixed;
  inset: 0;
  z-index: 60;
  background: rgba(5, 5, 10, 0.78);
  backdrop-filter: blur(10px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.lightbox-body {
  position: relative;
  margin: 0;
  padding: 3px;
  border-radius: 18px;
  background: linear-gradient(135deg, color-mix(in srgb, var(--c) 70%, transparent), transparent 55%);
  display: flex;
  flex-direction: column;
  max-height: 92vh;
}

.lightbox-close {
  position: absolute;
  top: 12px;
  right: 14px;
  z-index: 2;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.18);
  background: rgba(16, 16, 26, 0.6);
  color: rgba(245, 245, 247, 0.8);
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
  transition: background 0.2s ease;
}

.lightbox-close:hover {
  background: color-mix(in srgb, var(--c) 35%, transparent);
}

.lightbox-art-wrap {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  /* 图片未加载时撑起最小占位，避免 spinner 没有落脚空间；竖版/横版卡均自适应 */
  min-width: min(440px, 84vw);
  min-height: 220px;
}

.spinner {
  position: absolute;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  border: 3px solid color-mix(in srgb, var(--c) 30%, transparent);
  border-top-color: var(--c);
  animation: spin 0.9s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* 成员卡 1440×1920 竖版 / 支援卡 snap_full 1920×1080 横版，按自然比例适配视口 */
.lightbox-art {
  display: block;
  max-width: min(680px, 86vw);
  max-height: 68vh;
  border-radius: 15px;
  opacity: 1;
  transition: opacity 0.25s ease;
}

.lightbox-art.is-loading {
  opacity: 0;
}

.lightbox-meta {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 14px 6px 8px;
}

.lb-rarity {
  flex: none;
  padding: 2px 9px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 700;
  color: #101018;
  background: var(--c);
}

.lb-title {
  font-size: 16px;
  font-weight: 700;
  line-height: 1.5;
}

.lb-sub {
  font-size: 12px;
  color: rgba(245, 245, 247, 0.6);
}

/* 浮层过渡 */
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.22s ease;
}

.fade-enter-active .lightbox-body {
  transition: transform 0.24s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

.fade-enter-from .lightbox-body {
  transform: translateY(14px) scale(0.98);
}

/* ---------- 响应式 ---------- */
@media (max-width: 720px) {
  .grid {
    grid-template-columns: repeat(auto-fill, minmax(122px, 1fr));
    gap: 12px;
  }

  .band {
    padding: 18px 14px 20px;
  }
}
</style>
