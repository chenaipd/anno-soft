<script setup lang="ts">
// 主页即角色图鉴：仿 bdon.moe/characters（Moenotes）的乐队分组图鉴，收录全部 5 个乐队。
// 暗色风格与各角色展示页一致；数据与素材见同目录 gallery.ts 与 src/assets/characters/。
// 素材版权归 Bushiroad / Craft Egg / Ishimori，仅作学习演示用途。
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import {
  galleryBands,
  bandIcon,
  bandLogoWhite,
  characterThumb,
  characterSprite,
  type GalleryCharacter,
} from './gallery'

// 已有人物资料页的角色：卡片上提供"个人主页"入口（合并页 query 直达）
const showcasePaths: Record<number, string> = {
  2: '/dashboard/characters?c=anon',
  4: '/dashboard/characters?c=soyo',
  16: '/dashboard/characters?c=hotaru',
}

const active = ref<GalleryCharacter | null>(null)

const open = (c: GalleryCharacter) => {
  active.value = c
}
const close = () => {
  active.value = null
}

const onKeydown = (e: KeyboardEvent) => {
  if (e.key === 'Escape') close()
}
onMounted(() => window.addEventListener('keydown', onKeydown))
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  document.body.style.overflow = ''
})

// 弹窗打开时锁住背景滚动
watch(active, (v) => {
  document.body.style.overflow = v ? 'hidden' : ''
})
</script>

<template>
  <div class="gallery-page">
    <!-- 全页背景：五团色极光星野（共享组件） -->
    <PageBg :colors="galleryBands.map((b) => b.color)" />

    <header class="nav">
      <div class="nav-brand">Anno<span>Soft</span></div>
      <nav class="nav-links">
        <RouterLink to="/cards">卡牌图鉴</RouterLink>
        <RouterLink to="/ai-chat">AI 聊天</RouterLink>
        <RouterLink to="/dashboard">进入系统</RouterLink>
      </nav>
    </header>

    <section class="hero">
      <p class="kicker">BANG DREAM! · CHARACTER GALLERY</p>
      <h1 class="title">角色图鉴</h1>
      <p class="sub">
        寻访舞台上每一抹独一无二的光芒——聚光灯悄然亮起，少女们怀抱心爱的乐器轻声低语。点击卡片查看档案。
      </p>
    </section>

    <main class="bands">
      <section v-for="band in galleryBands" :key="band.id" class="band" :style="{ '--band': band.color }">
        <div class="band-head">
          <img class="band-icon" :src="bandIcon(band.id)" alt="" aria-hidden="true" />
          <img class="band-logo" :src="bandLogoWhite(band.id)" :alt="band.name" />
        </div>
        <p class="band-desc">{{ band.description }}</p>
        <div class="grid">
          <div
            v-for="c in band.characters"
            :key="c.id"
            class="card-wrap"
            :style="{ '--c': c.color }"
          >
            <button
              class="card"
              type="button"
              @click="open(c)"
            >
              <img
                class="thumb"
                :src="characterThumb(c)"
                :alt="c.name"
                loading="lazy"
                decoding="async"
              />
              <span class="part">{{ c.part }}</span>
              <div class="card-meta">
                <p class="name-cn" :style="{ color: c.color }">{{ c.name }}</p>
                <p class="name-en">{{ c.enName }}</p>
              </div>
            </button>
            <RouterLink
              v-if="showcasePaths[c.id]"
              class="card-home-link"
              :to="showcasePaths[c.id]"
            >个人主页 →</RouterLink>
          </div>
        </div>
      </section>
    </main>

    <footer class="footer">
      <p>
        资料与立绘素材来自 bdon.moe（Moenotes）· 素材版权归 Bushiroad / Craft Egg / Ishimori · 仅作学习演示用途
      </p>
    </footer>

    <!-- 角色详情弹窗 -->
    <Teleport to="body">
      <Transition name="fade">
        <div v-if="active" class="modal-overlay" @click.self="close">
          <article class="modal" :style="{ '--c': active.color }">
            <button class="modal-close" type="button" aria-label="关闭" @click="close">×</button>
            <div class="modal-art">
              <img :src="characterSprite(active)" :alt="active.name" />
            </div>
            <div class="modal-info">
              <p class="m-en">{{ active.enName }}</p>
              <h2 class="m-name">{{ active.name }}</h2>
              <div class="m-tags">
                <span class="m-part">{{ active.part }}</span>
                <span class="m-color"><i :style="{ background: active.color }"></i>{{ active.color }}</span>
              </div>
              <p v-if="active.catchCopy" class="m-catch">{{ active.catchCopy }}</p>
              <p v-if="active.description" class="m-desc">{{ active.description }}</p>
              <dl class="m-profile">
                <div v-if="active.birthday">
                  <dt>生日</dt>
                  <dd>{{ active.birthday }}<template v-if="active.constellation"> · {{ active.constellation }}</template></dd>
                </div>
                <div v-if="active.height">
                  <dt>身高</dt>
                  <dd>{{ active.height }}</dd>
                </div>
                <div v-if="active.school">
                  <dt>学校</dt>
                  <dd>{{ active.school }}</dd>
                </div>
                <div v-if="active.hobby">
                  <dt>兴趣</dt>
                  <dd>{{ active.hobby }}</dd>
                </div>
                <div v-if="active.favoriteFood">
                  <dt>喜欢的食物</dt>
                  <dd>{{ active.favoriteFood }}</dd>
                </div>
                <div v-if="active.cv">
                  <dt>声优</dt>
                  <dd>{{ active.cv }}</dd>
                </div>
              </dl>
            </div>
          </article>
        </div>
      </Transition>
    </Teleport>
  </div>
</template>

<style scoped>
.gallery-page {
  min-height: 100vh;
  /* 不能设不透明背景：会盖住 z-index:-1 的全页背景层 */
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

.nav-brand {
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 0.02em;
}

.nav-brand span {
  color: #6ec6e8;
}

.nav-links {
  display: flex;
  align-items: center;
  gap: 26px;
}

.nav-links a {
  color: rgba(245, 245, 247, 0.72);
  text-decoration: none;
  font-size: 14px;
  letter-spacing: 0.08em;
  transition: color 0.2s ease;
}

.nav-links a:hover {
  color: #f5f5f7;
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

/* ---------- 乐队区块 ---------- */
.bands {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0 clamp(20px, 6vw, 72px) 40px;
}

.band {
  margin-top: 56px;
  padding: 28px 28px 32px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-top: 2px solid color-mix(in srgb, var(--band) 65%, transparent);
}

.band-head {
  display: flex;
  align-items: center;
  gap: 16px;
}

.band-icon {
  width: 44px;
  height: 44px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.08);
  padding: 5px;
}

.band-logo {
  height: 34px;
  width: auto;
}

.band-desc {
  margin: 16px 0 4px;
  max-width: 760px;
  color: rgba(245, 245, 247, 0.62);
  font-size: 13px;
  line-height: 1.9;
  white-space: pre-line;
  border-left: 2px solid color-mix(in srgb, var(--band) 55%, transparent);
  padding-left: 14px;
}

/* ---------- 角色卡片网格 ---------- */
.grid {
  margin-top: 24px;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(148px, 1fr));
  gap: 18px;
}

.card-wrap {
  position: relative;
}

/* 已有独立展示页的角色：卡片右下角的"个人主页"入口 */
.card-home-link {
  position: absolute;
  right: 10px;
  bottom: 46px;
  z-index: 1;
  padding: 4px 10px;
  border-radius: 999px;
  font-size: 11px;
  letter-spacing: 0.04em;
  text-decoration: none;
  color: color-mix(in srgb, var(--c) 78%, #101018);
  background: rgba(8, 8, 14, 0.72);
  border: 1px solid color-mix(in srgb, var(--c) 55%, transparent);
  transition: background 0.2s ease, color 0.2s ease;
}

.card-home-link:hover {
  background: color-mix(in srgb, var(--c) 85%, #101018);
  color: #101018;
}

.card {
  position: relative;
  display: block;
  padding: 0;
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 14px;
  overflow: hidden;
  background: rgba(11, 11, 20, 0.5);
  cursor: pointer;
  aspect-ratio: 27 / 74;
  transition: transform 0.25s ease, box-shadow 0.25s ease, border-color 0.25s ease;
}

.card:hover {
  transform: translateY(-4px);
  border-color: color-mix(in srgb, var(--c) 60%, transparent);
  box-shadow: 0 14px 36px -12px color-mix(in srgb, var(--c) 45%, transparent);
}

.card .thumb {
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center top;
  display: block;
}

.part {
  position: absolute;
  top: 10px;
  left: 10px;
  padding: 3px 9px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
  color: #101018;
  background: var(--c);
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.4);
}

.card-meta {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 26px 12px 12px;
  background: linear-gradient(180deg, transparent, rgba(8, 8, 14, 0.88) 62%);
}

.name-cn {
  font-size: 15px;
  font-weight: 700;
  margin: 0 0 2px;
  text-shadow: 0 1px 6px rgba(0, 0, 0, 0.5);
}

.name-en {
  font-size: 11px;
  color: rgba(245, 245, 247, 0.62);
  letter-spacing: 0.04em;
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

/* ---------- 详情弹窗 ---------- */
.modal-overlay {
  position: fixed;
  inset: 0;
  z-index: 60;
  background: rgba(5, 5, 10, 0.72);
  backdrop-filter: blur(8px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.modal {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 44%) minmax(0, 56%);
  width: min(920px, 100%);
  max-height: min(640px, 100%);
  border-radius: 22px;
  overflow: hidden;
  background: rgba(16, 16, 26, 0.96);
  border: 1px solid color-mix(in srgb, var(--c) 40%, transparent);
  box-shadow: 0 30px 80px -20px color-mix(in srgb, var(--c) 35%, transparent);
}

.modal-close {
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
  transition: background 0.2s ease, color 0.2s ease;
}

.modal-close:hover {
  background: color-mix(in srgb, var(--c) 30%, transparent);
  color: #f5f5f7;
}

.modal-art {
  position: relative;
  min-height: 320px;
  background: radial-gradient(
    circle at 50% 42%,
    color-mix(in srgb, var(--c) 16%, transparent),
    transparent 70%
  );
  display: flex;
  align-items: center;
  justify-content: center;
}

.modal-art img {
  width: 100%;
  height: 100%;
  object-fit: contain;
  padding: 20px 10px;
}

.modal-info {
  padding: 34px 30px 28px;
  overflow-y: auto;
}

.m-en {
  font-size: 12px;
  letter-spacing: 0.22em;
  color: rgba(245, 245, 247, 0.5);
  text-transform: uppercase;
  margin-bottom: 6px;
}

.m-name {
  font-size: 30px;
  font-weight: 800;
  margin: 0 0 14px;
  color: color-mix(in srgb, var(--c) 72%, #f5f5f7);
}

.m-tags {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 18px;
}

.m-part {
  padding: 3px 12px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  color: #101018;
  background: var(--c);
}

.m-color {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 12px;
  color: rgba(245, 245, 247, 0.6);
  font-family: ui-monospace, 'SF Mono', Menlo, monospace;
}

.m-color i {
  width: 13px;
  height: 13px;
  border-radius: 4px;
  box-shadow: 0 0 8px color-mix(in srgb, var(--c) 70%, transparent);
}

.m-catch {
  margin: 0 0 12px;
  font-size: 15px;
  line-height: 1.8;
  color: color-mix(in srgb, var(--c) 62%, #f5f5f7);
}

.m-desc {
  margin: 0 0 20px;
  font-size: 13px;
  line-height: 2;
  color: rgba(245, 245, 247, 0.78);
  white-space: pre-line;
}

.m-profile {
  margin: 0;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}

.m-profile > div {
  display: grid;
  grid-template-columns: 92px 1fr;
  gap: 12px;
  padding: 10px 2px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  font-size: 13px;
}

.m-profile dt {
  color: rgba(245, 245, 247, 0.48);
  letter-spacing: 0.06em;
}

.m-profile dd {
  margin: 0;
  color: rgba(245, 245, 247, 0.88);
  line-height: 1.7;
  white-space: pre-line;
}

/* 弹窗过渡 */
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.22s ease;
}

.fade-enter-active .modal {
  transition: transform 0.24s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

.fade-enter-from .modal {
  transform: translateY(14px) scale(0.98);
}

/* ---------- 响应式 ---------- */
@media (max-width: 720px) {
  .grid {
    grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
    gap: 12px;
  }

  .band {
    padding: 20px 16px 22px;
  }

  .modal {
    grid-template-columns: 1fr;
    max-height: 92vh;
  }

  .modal-art {
    min-height: 220px;
  }

  .modal-art img {
    padding: 14px;
  }

  .modal-info {
    padding: 22px 20px 24px;
  }
}
</style>
