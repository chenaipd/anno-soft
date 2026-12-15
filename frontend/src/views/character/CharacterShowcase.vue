<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import type { ShowcaseConfig, ShowcaseTheme } from './showcase'

// 角色展示页共享组件：KV 夜景背景 + 玻璃拟态 + 滚动进度/入场动画 + 数据条 + 立绘 3D 倾斜 +
// 互动乐器（Web Audio 合成：钢琴/吉他/贝斯）+ 色彩展示 + marquee + 回到顶部。
// 动画只走 transform/opacity；prefers-reduced-motion 全部降级。
const props = defineProps<{
  config: ShowcaseConfig
  theme: ShowcaseTheme
}>()

// 主题 CSS 变量（根元素绑定，全组件复用）
const themeStyle = computed(() => ({
  '--c-light': props.theme.light,
  '--c-deep': props.theme.deep,
  '--c-rgb': props.theme.rgb,
}))

// 立绘：import.meta.glob 按 config.imgFileBase 匹配（放入 assets 即自动上屏）
const imgModule = import.meta.glob<string>('@/assets/home/{hotaru,anon,soyo}.{webp,png,jpg}', {
  eager: true,
  import: 'default',
})
const artImg = computed(() => {
  for (const [path, url] of Object.entries(imgModule)) {
    if (path.includes(`/${props.config.imgFileBase}.`)) return url
  }
  return ''
})

// 萤火虫粒子：硬编码分布（避免每次渲染抖动），动画只走 transform/opacity
interface Firefly {
  x: number
  y: number
  size: number
  duration: number
  delay: number
}
const fireflies: Firefly[] = [
  { x: 6, y: 22, size: 5, duration: 11, delay: 0.3 },
  { x: 14, y: 64, size: 4, duration: 13, delay: 1.8 },
  { x: 22, y: 38, size: 6, duration: 10, delay: 0.9 },
  { x: 31, y: 78, size: 4, duration: 14, delay: 2.6 },
  { x: 40, y: 18, size: 5, duration: 12, delay: 1.2 },
  { x: 49, y: 55, size: 3, duration: 9, delay: 0.5 },
  { x: 57, y: 30, size: 6, duration: 13, delay: 2.1 },
  { x: 66, y: 70, size: 4, duration: 11, delay: 0.7 },
  { x: 74, y: 24, size: 5, duration: 10, delay: 1.5 },
  { x: 82, y: 60, size: 4, duration: 15, delay: 2.9 },
  { x: 90, y: 40, size: 5, duration: 12, delay: 0.2 },
  { x: 95, y: 76, size: 3, duration: 14, delay: 1.1 },
]

// ---------- 互动乐器：Web Audio 合成 ----------
interface Tone {
  label: string
  freq: number
}
// 钢琴：C5–C6 白键
const pianoKeys: Tone[] = [
  { label: 'C5', freq: 523.25 },
  { label: 'D5', freq: 587.33 },
  { label: 'E5', freq: 659.25 },
  { label: 'F5', freq: 698.46 },
  { label: 'G5', freq: 783.99 },
  { label: 'A5', freq: 880.0 },
  { label: 'B5', freq: 987.77 },
  { label: 'C6', freq: 1046.5 },
]
// 吉他：标准调弦 E2 A2 D3 G3 B3 E4（低八度但在常规音箱可听）
const guitarStrings: Tone[] = [
  { label: 'E', freq: 82.41 },
  { label: 'A', freq: 110.0 },
  { label: 'D', freq: 146.83 },
  { label: 'G', freq: 196.0 },
  { label: 'B', freq: 246.94 },
  { label: 'E', freq: 329.63 },
]
// 贝斯：四弦 E A D G（提升一个八度保证小音箱可听）
const bassStrings: Tone[] = [
  { label: 'E', freq: 82.41 },
  { label: 'A', freq: 110.0 },
  { label: 'D', freq: 146.83 },
  { label: 'G', freq: 196.0 },
]
const tones = computed<Tone[]>(() => {
  if (props.config.instrument === 'piano') return pianoKeys
  if (props.config.instrument === 'guitar') return guitarStrings
  return bassStrings
})

let audioCtx: AudioContext | null = null
let analyser: AnalyserNode | null = null
const activeTone = ref(-1)
let glowTimer = 0

// 音频可视化：AnalyserNode 挂在主链路上，canvas 频谱条随声音律动
const vizCanvas = ref<HTMLCanvasElement | null>(null)
let vizRaf = 0

function ensureAnalyser(ctx: AudioContext) {
  if (!analyser) {
    analyser = ctx.createAnalyser()
    analyser.fftSize = 256
    analyser.smoothingTimeConstant = 0.82
    analyser.connect(ctx.destination)
  }
}

function startViz() {
  if (vizRaf || !analyser) return
  const data = new Uint8Array(analyser.frequencyBinCount)
  const loop = () => {
    vizRaf = requestAnimationFrame(loop)
    const canvas = vizCanvas.value
    if (!canvas || !analyser) return
    const dpr = window.devicePixelRatio || 1
    const w = canvas.clientWidth
    const h = canvas.clientHeight
    if (!w || !h) return
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
      canvas.width = Math.round(w * dpr)
      canvas.height = Math.round(h * dpr)
    }
    const c = canvas.getContext('2d')
    if (!c) return
    c.setTransform(dpr, 0, 0, dpr, 0, 0)
    c.clearRect(0, 0, w, h)
    analyser.getByteFrequencyData(data)
    const bars = 48
    const gap = 3
    const bw = (w - gap * (bars - 1)) / bars
    const grad = c.createLinearGradient(0, h, 0, 0)
    grad.addColorStop(0, props.theme.light)
    grad.addColorStop(1, props.theme.deep)
    c.fillStyle = grad
    for (let i = 0; i < bars; i++) {
      const v = data[Math.floor((i / bars) * data.length * 0.7)] / 255
      const bh = Math.max(2, v * (h - 4))
      const x = i * (bw + gap)
      if (typeof c.roundRect === 'function') {
        c.beginPath()
        c.roundRect(x, h - bh, bw, bh, 3)
        c.fill()
      } else {
        c.fillRect(x, h - bh, bw, bh)
      }
    }
  }
  loop()
}

// 单音（钢琴：正弦 + 指数包络）
function playNote(freq: number, index: number) {
  audioCtx ??= new AudioContext()
  const ctx = audioCtx
  if (ctx.state === 'suspended') {
    ctx.resume()
  }
  ensureAnalyser(ctx)
  const osc = ctx.createOscillator()
  const gain = ctx.createGain()
  osc.type = 'sine'
  osc.frequency.value = freq
  // 指数包络：快起慢落，模拟"亮起—熄灭"
  const t = ctx.currentTime
  gain.gain.setValueAtTime(0.0001, t)
  gain.gain.exponentialRampToValueAtTime(0.22, t + 0.02)
  gain.gain.exponentialRampToValueAtTime(0.0001, t + 1.4)
  osc.connect(gain).connect(analyser!)
  osc.start(t)
  osc.stop(t + 1.5)
  glow(index)
}

// 拨弦（吉他/贝斯：主音 + 八度泛音层，快衰减）
function pluck(freq: number, index: number) {
  audioCtx ??= new AudioContext()
  const ctx = audioCtx
  if (ctx.state === 'suspended') {
    ctx.resume()
  }
  const t = ctx.currentTime
  const isBass = props.config.instrument === 'bass'
  const decay = isBass ? 1.8 : 0.9

  ensureAnalyser(ctx)
  const master = ctx.createGain()
  master.gain.setValueAtTime(0.0001, t)
  master.gain.exponentialRampToValueAtTime(0.3, t + 0.008)
  master.gain.exponentialRampToValueAtTime(0.0001, t + decay)
  master.connect(analyser!)

  const main = ctx.createOscillator()
  main.type = isBass ? 'sine' : 'triangle'
  main.frequency.value = freq
  main.connect(master)
  main.start(t)
  main.stop(t + decay + 0.1)

  // 泛音层：让拨弦更有"金属感"
  const harmonic = ctx.createOscillator()
  harmonic.type = 'sine'
  harmonic.frequency.value = freq * 2
  const hGain = ctx.createGain()
  hGain.gain.value = isBass ? 0.12 : 0.25
  harmonic.connect(hGain).connect(master)
  harmonic.start(t)
  harmonic.stop(t + decay + 0.1)
  glow(index)
}

function onTone(freq: number, index: number) {
  if (props.config.instrument === 'piano') playNote(freq, index)
  else pluck(freq, index)
}

// 发音体点亮 + 启动频谱
function glow(index: number) {
  activeTone.value = index
  window.clearTimeout(glowTimer)
  glowTimer = window.setTimeout(() => (activeTone.value = -1), 600)
  startViz()
}

// ---------- 立绘面板 3D 倾斜（主页卡片同配方：只写 CSS 变量，rAF 合帧） ----------
const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
let tiltRaf = 0

function onArtMove(e: MouseEvent) {
  if (reduceMotion) return
  const el = e.currentTarget as HTMLElement
  if (tiltRaf) return
  tiltRaf = requestAnimationFrame(() => {
    tiltRaf = 0
    const rect = el.getBoundingClientRect()
    const x = (e.clientX - rect.left) / rect.width - 0.5
    const y = (e.clientY - rect.top) / rect.height - 0.5
    el.style.setProperty('--rx', `${(-y * 7).toFixed(2)}deg`)
    el.style.setProperty('--ry', `${(x * 9).toFixed(2)}deg`)
  })
}

function onArtLeave() {
  const el = document.querySelector('.art-panel') as HTMLElement | null
  el?.style.setProperty('--rx', '0deg')
  el?.style.setProperty('--ry', '0deg')
}

// ---------- Hero 逐字入场 ----------
const nameChars = computed(() => Array.from(props.config.nameJp))

// ---------- 鼠标跟随光晕（根容器 absolute 层，transform 定位；坐标换算到内容系，嵌入布局不越界） ----------
const pageEl = ref<HTMLElement | null>(null)
const glowEl = ref<HTMLElement | null>(null)
let glowRaf = 0
let glowPos = { x: 0, y: 0 }

function onPageMove(e: PointerEvent) {
  if (reduceMotion) return
  const rect = pageEl.value?.getBoundingClientRect()
  glowPos = { x: e.clientX - (rect?.left ?? 0), y: e.clientY - (rect?.top ?? 0) }
  if (glowRaf) return
  glowRaf = requestAnimationFrame(() => {
    glowRaf = 0
    glowEl?.value?.style.setProperty('transform', `translate3d(${glowPos.x}px, ${glowPos.y}px, 0)`)
  })
}

// ---------- 点击萤火粒子爆发 ----------
interface Burst {
  id: number
  x: number
  y: number
}
const bursts = ref<Burst[]>([])
let burstId = 0

function onPageClick(e: MouseEvent) {
  if (reduceMotion) return
  const id = ++burstId
  const rect = pageEl.value?.getBoundingClientRect()
  bursts.value.push({ id, x: e.clientX - (rect?.left ?? 0), y: e.clientY - (rect?.top ?? 0) })
  window.setTimeout(() => {
    bursts.value = bursts.value.filter((b) => b.id !== id)
  }, 900)
}

// 火花方向：按序号确定性分布（角度 + 距离伪随机），避免每次渲染抖动
function sparkStyle(n: number) {
  const angle = (n / 10) * Math.PI * 2 + n * 0.7
  const dist = 40 + ((n * 37) % 50)
  return {
    '--dx': `${Math.round(Math.cos(angle) * dist)}px`,
    '--dy': `${Math.round(Math.sin(angle) * dist)}px`,
    animationDelay: `${(n % 5) * 0.03}s`,
  }
}

// ---------- 数据条数字滚动（纯数字项从 0 滚到目标值） ----------
const statDisplay = ref<string[]>([])

function setupCountUp() {
  statDisplay.value = props.config.stats.map((s) => s.value)
  if (reduceMotion) return
  props.config.stats.forEach((s, i) => {
    if (!/^[0-9.]+$/.test(s.value)) return // '#FF8899'、'Keys & Vocal' 等保持静态
    const target = parseFloat(s.value)
    const decimals = s.value.includes('.') ? s.value.split('.')[1].length : 0
    const start = performance.now()
    const dur = 1200
    const tick = (now: number) => {
      const p = Math.min(1, (now - start) / dur)
      const eased = 1 - Math.pow(1 - p, 3)
      statDisplay.value[i] = (target * eased).toFixed(decimals)
      if (p < 1) requestAnimationFrame(tick)
    }
    requestAnimationFrame(tick)
  })
}

// ---------- 主视觉图滚动视差 ----------
const kvParallax = ref(0)

// ---------- 滚动进度条 + 回到顶部（滚动源适配：独立页=window，嵌入布局=最近可滚动祖先如 el-main） ----------
const progress = ref(0)
const showTop = ref(false)
let scrollEl: HTMLElement | Window = window

function findScrollParent(el: HTMLElement | null): HTMLElement | Window {
  let p = el?.parentElement ?? null
  while (p) {
    const oy = getComputedStyle(p).overflowY
    if (oy === 'auto' || oy === 'scroll') return p
    p = p.parentElement
  }
  return window
}

function onScroll() {
  const el = scrollEl instanceof Window ? document.documentElement : scrollEl
  const max = el.scrollHeight - el.clientHeight
  const top = el.scrollTop
  progress.value = max > 0 ? top / max : 0
  showTop.value = top > 400
  kvParallax.value = Math.min(90, top * 0.06)
}

function backTop() {
  scrollEl.scrollTo({ top: 0, behavior: 'smooth' })
}

// ---------- 滚动入场：IntersectionObserver 给 .reveal 加 .in（先挂 root 类避免无 JS 时内容隐藏） ----------
let observer: IntersectionObserver | null = null

onMounted(() => {
  scrollEl = findScrollParent(pageEl.value)
  // capture 捕获阶段监听：scroll 不冒泡，capture 才能收到嵌套滚动容器（el-main）的事件
  window.addEventListener('scroll', onScroll, { passive: true, capture: true })
  onScroll()
  setupCountUp()
  if (reduceMotion) return
  document.querySelector('.showcase-page')?.classList.add('reveal-ready')
  observer = new IntersectionObserver(
    (entries) => {
      for (const entry of entries) {
        if (entry.isIntersecting) {
          entry.target.classList.add('in')
          observer?.unobserve(entry.target)
        }
      }
    },
    { threshold: 0.12 },
  )
  document.querySelectorAll('.reveal').forEach((el) => observer?.observe(el))
})

onBeforeUnmount(() => {
  window.removeEventListener('scroll', onScroll, { capture: true })
  window.clearTimeout(glowTimer)
  cancelAnimationFrame(glowRaf)
  cancelAnimationFrame(vizRaf)
  observer?.disconnect()
  audioCtx?.close()
  audioCtx = null
  analyser = null
})
</script>

<template>
  <div ref="pageEl" class="showcase-page" :style="themeStyle" @pointermove="onPageMove" @click="onPageClick">
    <!-- 全页背景：官方 KV 夜景 + 压暗渐变（主页同配方） -->
    <div class="page-bg" aria-hidden="true"></div>

    <!-- 鼠标跟随光晕 -->
    <div ref="glowEl" class="cursor-glow" aria-hidden="true"></div>

    <!-- 点击萤火粒子爆发 -->
    <div class="bursts" aria-hidden="true">
      <div v-for="b in bursts" :key="b.id" class="burst" :style="{ left: `${b.x}px`, top: `${b.y}px` }">
        <span v-for="n in 10" :key="n" class="spark" :style="sparkStyle(n)"></span>
      </div>
    </div>

    <!-- 萤火虫粒子层 -->
    <div class="fireflies" aria-hidden="true">
      <span v-for="(f, i) in fireflies" :key="i" class="firefly" :style="{
        left: `${f.x}%`,
        top: `${f.y}%`,
        width: `${f.size}px`,
        height: `${f.size}px`,
        '--drift-duration': `${f.duration}s`,
        '--blink-delay': `${f.delay}s`,
      }"></span>
    </div>

    <!-- 顶部滚动进度条 -->
    <div class="scroll-progress" aria-hidden="true">
      <span :style="{ transform: `scaleX(${progress})` }"></span>
    </div>

    <!-- 顶部导航 -->
    <header class="nav">
      <div class="nav-brand">Anno<span>Soft</span></div>
      <nav class="nav-links">
        <RouterLink to="/">主页</RouterLink>
        <RouterLink to="/ai-chat">AI 聊天</RouterLink>
        <RouterLink to="/dashboard">进入系统</RouterLink>
      </nav>
    </header>

    <!-- 主视觉 -->
    <section class="hero reveal">
      <!-- Aurora 极光背景流 -->
      <div class="aurora" aria-hidden="true">
        <span class="a a1"></span>
        <span class="a a2"></span>
        <span class="a a3"></span>
      </div>
      <!-- 角色符号（装饰） -->
      <svg v-if="config.symbol === 'diamond'" class="symbol" viewBox="0 0 64 64" aria-hidden="true">
        <defs>
          <linearGradient :id="`sg-${config.imgFileBase}`" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0" stop-color="var(--c-light)" />
            <stop offset="1" stop-color="var(--c-deep)" />
          </linearGradient>
        </defs>
        <path class="symbol-main" d="M32 4 L38.5 25.5 L60 32 L38.5 38.5 L32 60 L25.5 38.5 L4 32 L25.5 25.5 Z" :fill="`url(#sg-${config.imgFileBase})`" />
        <path class="symbol-sub" d="M49 10 L51.5 18 L59.5 20.5 L51.5 23 L49 31 L46.5 23 L38.5 20.5 L46.5 18 Z" :fill="theme.light" opacity="0.8" />
      </svg>
      <svg v-else-if="config.symbol === 'pick'" class="symbol" viewBox="0 0 64 64" aria-hidden="true">
        <path class="symbol-main" d="M32 6 C48 10 56 26 40 44 C34 52 30 52 24 44 C8 26 16 10 32 6 Z" :fill="theme.light" opacity="0.9" />
        <path class="symbol-sub" d="M32 16 L35 25 L44 28 L35 31 L32 40 L29 31 L20 28 L29 25 Z" :fill="theme.deep" opacity="0.85" />
      </svg>
      <svg v-else class="symbol" viewBox="0 0 64 64" aria-hidden="true">
        <path class="symbol-main" d="M42 6 C52 10 54 18 50 26 C48 20 44 16 38 14 C40 22 38 28 30 30 L30 48 A10 10 0 1 1 24 38.5 L24 12 Z" :fill="theme.light" opacity="0.9" />
      </svg>
      <p class="kicker">{{ config.kicker }}</p>
      <h1 class="title">
        <span class="t-theme">
          <span v-for="(ch, i) in nameChars" :key="i" class="hero-char" :style="{ '--char-delay': `${i * 0.09}s` }">{{ ch }}</span>
        </span>
      </h1>
      <p class="title-en">{{ config.titleEn }}</p>
      <p class="sub">{{ config.tagline }}</p>

      <!-- 数据条 -->
      <div class="hero-stats">
        <div v-for="(s, i) in config.stats" :key="s.label" class="stat">
          <p class="stat-value" :class="{ 'stat-color': s.color }">
            {{ statDisplay[i] ?? s.value }}<span v-if="s.unit" class="stat-unit">{{ s.unit }}</span>
          </p>
          <p class="stat-label">{{ s.label }}</p>
        </div>
      </div>
    </section>

    <!-- 立绘 + 档案 -->
    <section class="profile">
      <div class="art-panel reveal" @mousemove="onArtMove" @mouseleave="onArtLeave">
        <template v-if="artImg">
          <img class="art-img" :src="artImg" :alt="`${config.nameJp} 立绘`" loading="lazy" decoding="async" />
        </template>
        <div v-else class="art-placeholder">
          <span class="art-placeholder-name" lang="ja">{{ config.nameJp }}</span>
          <span class="art-placeholder-hint">立绘待补充：放入 src/assets/home/{{ config.imgFileBase }}.webp 自动显示</span>
        </div>
        <span class="art-name" lang="ja">{{ config.nameJp }}</span>
      </div>

      <div class="profile-panel reveal">
        <h2 class="panel-title">PROFILE <span class="panel-title-sub">档案</span></h2>
        <dl class="profile-grid">
          <div v-for="p in config.profile" :key="p.label" class="profile-item">
            <dt class="profile-label">{{ p.label }}</dt>
            <dd class="profile-value">
              {{ p.value }}
              <span v-if="p.color" class="color-dot" :style="{ background: p.color }"></span>
            </dd>
          </div>
        </dl>
        <p class="profile-desc">{{ config.bio }}</p>
      </div>
    </section>

    <!-- 乐队简介 -->
    <section class="about">
      <div class="about-panel reveal">
        <h2 class="panel-title">ABOUT <span class="panel-title-sub">{{ config.kicker.split('·').pop()?.trim() }}</span></h2>
        <p class="about-lead">{{ config.about.lead }}</p>
        <p class="about-text">{{ config.about.text }}</p>
        <p v-if="config.about.note" class="about-note">{{ config.about.note }}</p>
      </div>
    </section>

    <!-- 乐队主视觉 -->
    <section v-if="config.bandKv" class="kv-sec reveal">
      <h2 class="panel-title section-title">KEY VISUAL <span class="panel-title-sub">主视觉</span></h2>
      <figure class="kv-panel">
        <!-- 外层做滚动视差，内层 img 做 hover 缩放，两层 transform 互不打架 -->
        <div class="kv-parallax" :style="{ transform: `translateY(${kvParallax}px)` }">
          <img class="kv-img" :src="config.bandKv.src" alt="乐队主视觉图" loading="lazy" decoding="async" />
        </div>
        <figcaption v-if="config.bandKv.caption" class="kv-caption">{{ config.bandKv.caption }}</figcaption>
      </figure>
    </section>

    <!-- 色彩展示 -->
    <section class="colors reveal">
      <h2 class="panel-title section-title">COLORS <span class="panel-title-sub">色彩</span></h2>
      <div v-if="config.showColorMix" class="mix-panel">
        <span class="beam beam-r" aria-hidden="true"></span>
        <span class="beam beam-g" aria-hidden="true"></span>
        <span class="beam beam-b" aria-hidden="true"></span>
        <span class="mix-result" aria-hidden="true"></span>
        <p class="mix-label">{{ config.mixLabel }}</p>
      </div>
      <div class="swatch-row">
        <div v-for="s in config.colorCards" :key="s.hex + s.name" class="swatch-card" :class="{ 'swatch-glow': s.glow }">
          <span class="swatch-chip" :style="{ background: s.hex }"></span>
          <div>
            <p class="swatch-hex">{{ s.hex }}</p>
            <p class="swatch-name">{{ s.name }}</p>
          </div>
        </div>
      </div>
    </section>

    <!-- 特色卡片 -->
    <section class="traits">
      <article v-for="c in config.extraCards" :key="c.title" class="trait-card reveal">
        <h3 class="trait-title">{{ c.title }}</h3>
        <p class="trait-desc">{{ c.desc }}</p>
      </article>
    </section>

    <!-- 互动乐器 -->
    <section class="instr-sec reveal">
      <h2 class="panel-title section-title">
        {{ config.instrument === 'piano' ? 'KEYBOARD' : config.instrument === 'guitar' ? 'GUITAR' : 'BASS' }}
        <span class="panel-title-sub">奏响她的音色</span>
      </h2>

      <!-- 钢琴：立式琴键 -->
      <div v-if="config.instrument === 'piano'" class="piano">
        <button v-for="(k, i) in tones" :key="i" class="piano-key" :class="{ active: activeTone === i }"
          type="button" @pointerdown="onTone(k.freq, i)">
          <span class="key-note">{{ k.label }}</span>
        </button>
      </div>

      <!-- 吉他/贝斯：弦床 -->
      <div v-else class="strings">
        <button v-for="(s, i) in tones" :key="i" class="string-bar" :class="{ active: activeTone === i }"
          type="button" @pointerdown="onTone(s.freq, i)">
          <span class="string-label">{{ s.label }}</span>
          <span class="string-line" aria-hidden="true"></span>
        </button>
      </div>

      <p class="instr-hint">{{ config.instrumentHint }}</p>
      <!-- 音频可视化频谱（弹奏时律动） -->
      <canvas ref="vizCanvas" class="viz" aria-hidden="true"></canvas>
    </section>

    <!-- 滚动横幅：纯 CSS transform 动画 -->
    <div class="marquee" aria-hidden="true">
      <div class="marquee-track">
        <span v-for="n in 2" :key="n" class="marquee-content">
          {{ config.marquee }}&nbsp;&nbsp;·&nbsp;&nbsp;
        </span>
      </div>
    </div>

    <footer class="footer">
      <p>
        粉丝向主题演示页 · 资料整理自
        <a :href="config.sourceUrl" target="_blank" rel="noopener noreferrer">{{ config.sourceName }}</a>（CC BY-NC-SA 4.0）
        · 素材 © BanG Dream! Project · AnnoSoft
      </p>
    </footer>

    <!-- 回到顶部 -->
    <button v-show="showTop" class="back-top" type="button" aria-label="回到顶部" @click="backTop">
      <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true">
        <path d="M12 4 L20 12 L16 12 L16 20 L8 20 L8 12 L4 12 Z" fill="currentColor" />
      </svg>
    </button>
  </div>
</template>

<style scoped>
.showcase-page {
  position: relative;
  min-height: 100vh;
  /* 不能设不透明背景：会盖住 z-index:-1 的全页背景层 */
  color: #f5f5f7;
  overflow-x: hidden;
}

/* ---------- 全页背景（主页同配方） ---------- */
.page-bg {
  position: fixed;
  inset: 0;
  background: linear-gradient(160deg, #101018 0%, #16162a 45%, #101a2c 100%);
  z-index: -2;
}

.page-bg::after {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(
    180deg,
    rgba(11, 11, 20, 0.78) 0%,
    rgba(11, 11, 20, 0.62) 40%,
    rgba(11, 11, 20, 0.9) 100%
  );
}

/* ---------- 鼠标跟随光晕 ---------- */
.cursor-glow {
  position: absolute;
  left: -260px;
  top: -260px;
  width: 520px;
  height: 520px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(var(--c-rgb), 0.13), transparent 62%);
  pointer-events: none;
  z-index: 0;
  will-change: transform;
}

/* 触屏设备不显示 */
@media (hover: none) {
  .cursor-glow {
    display: none;
  }
}

/* ---------- 点击萤火粒子爆发 ---------- */
.bursts {
  position: absolute;
  inset: 0;
  pointer-events: none;
  z-index: 15;
}

.burst {
  position: absolute;
}

.spark {
  position: absolute;
  width: 6px;
  height: 6px;
  margin: -3px 0 0 -3px;
  border-radius: 50%;
  background: var(--c-light);
  box-shadow: 0 0 8px rgba(var(--c-rgb), 0.85);
  animation: spark-fly 0.7s ease-out both;
}

@keyframes spark-fly {
  from {
    opacity: 1;
    transform: translate(0, 0) scale(1);
  }

  to {
    opacity: 0;
    transform: translate(var(--dx), var(--dy)) scale(0.25);
  }
}

/* ---------- 萤火虫粒子（主题色） ---------- */
.fireflies {
  position: fixed;
  inset: 0;
  z-index: -1;
  pointer-events: none;
}

.firefly {
  position: absolute;
  border-radius: 50%;
  background: radial-gradient(circle, var(--c-light) 0%, var(--c-deep) 45%, transparent 70%);
  box-shadow: 0 0 12px 3px rgba(var(--c-rgb), 0.55);
  opacity: 0.7;
  animation:
    firefly-drift var(--drift-duration) ease-in-out infinite alternate,
    firefly-blink 5s ease-in-out var(--blink-delay) infinite;
  will-change: transform, opacity;
}

@keyframes firefly-drift {
  from {
    transform: translate(0, 0);
  }

  to {
    transform: translate(26px, -42px);
  }
}

@keyframes firefly-blink {
  0%,
  100% {
    opacity: 0.12;
  }

  50% {
    opacity: 0.85;
  }
}

/* ---------- 滚动进度条 ---------- */
.scroll-progress {
  position: sticky;
  top: 0;
  height: 3px;
  z-index: 20;
  background: rgba(255, 255, 255, 0.04);
}

.scroll-progress span {
  display: block;
  height: 100%;
  background: linear-gradient(90deg, var(--c-light), var(--c-deep));
  box-shadow: 0 0 10px rgba(var(--c-rgb), 0.7);
  transform-origin: left;
  transform: scaleX(0);
}

/* ---------- 导航 ---------- */
.nav {
  display: flex;
  align-items: center;
  justify-content: space-between;
  max-width: 1080px;
  margin: 0 auto;
  padding: 24px 32px;
}

.nav-brand {
  font-size: 20px;
  font-weight: 700;
  letter-spacing: 1px;
}

.nav-brand span {
  background: linear-gradient(135deg, #ff4d6d, #6ec6e8);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.nav-links {
  display: flex;
  gap: 28px;
}

.nav-links a {
  color: #9a9ab0;
  text-decoration: none;
  font-size: 14px;
  transition: color 0.2s ease;
}

.nav-links a:hover {
  color: #f5f5f7;
}

/* ---------- 主视觉 ---------- */
.hero {
  position: relative;
  max-width: 1080px;
  margin: 0 auto;
  padding: 80px 32px 60px;
  text-align: center;
}

/* Aurora 极光背景流：大模糊色块缓慢漂移 */
.aurora {
  position: absolute;
  inset: -40px 0 0;
  overflow: hidden;
  pointer-events: none;
}

.aurora .a {
  position: absolute;
  width: 420px;
  height: 420px;
  border-radius: 50%;
  filter: blur(70px);
  opacity: 0.22;
  will-change: transform;
}

.a1 {
  left: -60px;
  top: -40px;
  background: var(--c-deep);
  animation: aurora-a 16s ease-in-out infinite alternate;
}

.a2 {
  right: -40px;
  top: 30px;
  background: #6ec6e8;
  opacity: 0.14;
  animation: aurora-b 20s ease-in-out infinite alternate;
}

.a3 {
  left: 40%;
  bottom: -120px;
  background: var(--c-light);
  opacity: 0.16;
  animation: aurora-a 24s ease-in-out infinite alternate-reverse;
}

@keyframes aurora-a {
  from {
    transform: translate(0, 0) scale(1);
  }

  to {
    transform: translate(70px, 40px) scale(1.18);
  }
}

@keyframes aurora-b {
  from {
    transform: translate(0, 0) scale(1.1);
  }

  to {
    transform: translate(-60px, -30px) scale(0.92);
  }
}

/* 角色符号 */
.symbol {
  width: 56px;
  height: 56px;
  margin-bottom: 18px;
  filter: drop-shadow(0 0 14px rgba(var(--c-rgb), 0.6));
  animation: symbol-spin 14s linear infinite;
}

.symbol-sub {
  animation: symbol-twinkle 2.4s ease-in-out infinite;
}

@keyframes symbol-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes symbol-twinkle {
  0%,
  100% {
    opacity: 0.25;
  }

  50% {
    opacity: 1;
  }
}

.kicker {
  font-size: 13px;
  letter-spacing: 4px;
  text-transform: uppercase;
  color: #9a9ab0;
  margin-bottom: 22px;
  /* hero 区背后是 KV 画面最亮的部分，投影保证灰字可读 */
  text-shadow: 0 1px 12px rgba(11, 11, 20, 0.9);
}

.title {
  font-size: clamp(48px, 9vw, 96px);
  font-weight: 800;
  line-height: 1.15;
  letter-spacing: 6px;
}

/* 主题渐变文字 + 流光扫过 */
.t-theme {
  background: linear-gradient(135deg, var(--c-light), var(--c-deep), var(--c-light));
  background-size: 200% auto;
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  filter: drop-shadow(0 0 28px rgba(var(--c-rgb), 0.35));
  animation: shine 6s linear infinite;
}

@keyframes shine {
  to {
    background-position: 200% center;
  }
}

/* Hero 逐字入场 */
.hero-char {
  display: inline-block;
  background: linear-gradient(135deg, var(--c-light), var(--c-deep));
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
  opacity: 0;
  animation: char-in 0.7s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: var(--char-delay, 0s);
}

@keyframes char-in {
  from {
    opacity: 0;
    transform: translateY(34px) scale(0.8);
    filter: blur(8px);
  }

  to {
    opacity: 1;
    transform: translateY(0) scale(1);
    filter: blur(0);
  }
}

.title-en {
  margin-top: 14px;
  font-size: 14px;
  letter-spacing: 6px;
  color: #6b6b85;
}

.sub {
  margin-top: 20px;
  color: #9a9ab0;
  font-size: 16px;
  text-shadow: 0 1px 12px rgba(11, 11, 20, 0.9);
}

/* ---------- 数据条 ---------- */
.hero-stats {
  margin-top: 44px;
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  padding: 26px 20px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
}

@media (max-width: 760px) {
  .hero-stats {
    grid-template-columns: repeat(2, 1fr);
  }
}

.stat-value {
  font-size: 26px;
  font-weight: 800;
  letter-spacing: 1px;
  background: linear-gradient(135deg, var(--c-light), var(--c-deep));
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

/* 颜色项：本体就是颜色，不加渐变 */
.stat-value.stat-color {
  background: none;
  color: var(--c-light);
  text-shadow: 0 0 16px rgba(var(--c-rgb), 0.5);
}

.stat-unit {
  font-size: 14px;
  font-weight: 400;
  margin-left: 2px;
}

.stat-label {
  margin-top: 6px;
  font-size: 11px;
  letter-spacing: 2px;
  color: #9a9ab0;
  text-shadow: 0 1px 10px rgba(11, 11, 20, 0.9);
}

/* ---------- 立绘 + 档案 ---------- */
.profile {
  max-width: 1080px;
  margin: 0 auto;
  padding: 40px 32px;
  display: grid;
  grid-template-columns: 1.1fr 1fr;
  gap: 28px;
  align-items: stretch;
}

@media (max-width: 860px) {
  .profile {
    grid-template-columns: 1fr;
  }
}

/* 玻璃拟态面板（主页卡片同配方） */
.art-panel,
.profile-panel {
  position: relative;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  border-radius: 20px;
  overflow: hidden;
}

/* 立绘面板：主题色径向辉光衬底 + 3D 倾斜（CSS 变量驱动） */
.art-panel {
  --rx: 0deg;
  --ry: 0deg;
  min-height: 420px;
  background:
    radial-gradient(120% 90% at 75% 18%, rgba(var(--c-rgb), 0.22), transparent 60%),
    rgba(255, 255, 255, 0.03);
  transform: perspective(900px) rotateX(var(--rx)) rotateY(var(--ry));
  transition: transform 0.12s ease-out;
  will-change: transform;
}

.art-img {
  position: absolute;
  right: -12px;
  bottom: 0;
  height: 100%;
  max-width: 78%;
  object-fit: contain;
  object-position: bottom right;
  filter: drop-shadow(0 12px 24px rgba(0, 0, 0, 0.45));
}

/* 无立绘占位：竖排名 + 光效 */
.art-placeholder {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 18px;
}

.art-placeholder::before {
  content: '';
  position: absolute;
  width: 240px;
  height: 240px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(var(--c-rgb), 0.2), transparent 65%);
}

.art-placeholder-name {
  writing-mode: vertical-rl;
  font-size: 64px;
  font-weight: 700;
  letter-spacing: 16px;
  background: linear-gradient(180deg, var(--c-light), var(--c-deep));
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.art-placeholder-hint {
  font-size: 12px;
  color: #6b6b85;
}

/* 竖排日文名（面板左上角装饰） */
.art-name {
  position: absolute;
  left: 28px;
  top: 28px;
  writing-mode: vertical-rl;
  font-size: 40px;
  font-weight: 700;
  letter-spacing: 12px;
  line-height: 1;
  background: linear-gradient(180deg, var(--c-light), var(--c-deep));
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.profile-panel {
  padding: 40px;
}

.panel-title {
  font-size: 22px;
  font-weight: 700;
  margin-bottom: 28px;
  letter-spacing: 2px;
}

.panel-title-sub {
  margin-left: 10px;
  font-size: 14px;
  font-weight: 400;
  color: #9a9ab0;
  /* section 标题不套玻璃面板、直接压在 KV 画面上，投影保证副标题可读 */
  text-shadow: 0 1px 10px rgba(11, 11, 20, 0.9);
}

.section-title {
  margin-bottom: 24px;
}

.profile-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
  margin-bottom: 24px;
}

.profile-item {
  padding: 16px 18px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.07);
}

.profile-label {
  font-size: 12px;
  letter-spacing: 2px;
  color: #6b6b85;
  margin-bottom: 6px;
}

.profile-value {
  font-size: 15px;
  color: #f5f5f7;
  display: flex;
  align-items: center;
  gap: 8px;
}

/* 代表色色板小圆点 */
.color-dot {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.35);
  box-shadow: 0 0 8px rgba(var(--c-rgb), 0.5);
  flex-shrink: 0;
}

.profile-desc {
  color: #9a9ab0;
  font-size: 14px;
  line-height: 1.9;
}

/* ---------- 乐队简介 ---------- */
.about {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0 32px 24px;
}

.about-panel {
  position: relative;
  padding: 40px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  border-radius: 20px;
  overflow: hidden;
}

/* 主题色辉光衬底（左上角） */
.about-panel::before {
  content: '';
  position: absolute;
  left: -80px;
  top: -80px;
  width: 280px;
  height: 280px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(var(--c-rgb), 0.14), transparent 65%);
  pointer-events: none;
}

.about-lead {
  font-size: 18px;
  font-weight: 700;
  color: #f5f5f7;
  margin-bottom: 14px;
}

.about-text {
  color: #9a9ab0;
  font-size: 14px;
  line-height: 1.9;
  margin-bottom: 16px;
}

.about-note {
  color: #6b6b85;
  font-size: 13px;
  line-height: 1.8;
}

/* ---------- 乐队主视觉 ---------- */
.kv-sec {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0 32px 24px;
}

.kv-panel {
  position: relative;
  margin: 0;
  border-radius: 20px;
  overflow: hidden;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
}

/* 外层视差层，内层图 hover 缩放 */
.kv-parallax {
  will-change: transform;
}

.kv-img {
  display: block;
  width: 100%;
  height: auto;
  transition: transform 0.6s cubic-bezier(0.22, 1, 0.36, 1);
  will-change: transform;
}

.kv-panel:hover .kv-img {
  transform: scale(1.04);
}

.kv-caption {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 32px 20px 14px;
  text-align: center;
  font-size: 12px;
  letter-spacing: 2px;
  color: rgba(245, 245, 247, 0.75);
  /* 底部压暗渐变保证文字可读 */
  background: linear-gradient(180deg, transparent, rgba(11, 11, 20, 0.72));
}

/* ---------- 色彩展示 ---------- */
.colors {
  max-width: 1080px;
  margin: 0 auto;
  padding: 24px 32px;
}

.mix-panel {
  position: relative;
  height: 220px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  overflow: hidden;
  margin-bottom: 18px;
}

/* RGB 三原色光束：纯色低透明 + blur，缓慢平移 */
.beam {
  position: absolute;
  top: -20%;
  width: 120px;
  height: 140%;
  filter: blur(28px);
  opacity: 0.5;
  animation: beam-sway 9s ease-in-out infinite alternate;
}

.beam-r {
  left: 18%;
  background: #ff3b3b;
  transform: rotate(14deg);
}

.beam-g {
  left: 50%;
  background: #35ff6e;
  transform: rotate(-4deg);
  animation-delay: -3s;
}

.beam-b {
  left: 76%;
  background: #3b7bff;
  transform: rotate(10deg);
  animation-delay: -6s;
}

@keyframes beam-sway {
  from {
    translate: -26px 0;
  }

  to {
    translate: 26px 0;
  }
}

/* 交汇处的光斑 */
.mix-result {
  position: absolute;
  left: 50%;
  top: 50%;
  width: 180px;
  height: 180px;
  transform: translate(-50%, -50%);
  border-radius: 50%;
  background: radial-gradient(circle, rgba(var(--c-rgb), 0.55), rgba(255, 255, 153, 0.25) 55%, transparent 72%);
  filter: blur(6px);
  animation: result-pulse 5s ease-in-out infinite;
}

@keyframes result-pulse {
  0%,
  100% {
    opacity: 0.75;
    scale: 0.94;
  }

  50% {
    opacity: 1;
    scale: 1.05;
  }
}

.mix-label {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 16px;
  text-align: center;
  font-size: 12px;
  letter-spacing: 2px;
  color: #6b6b85;
}

.swatch-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 18px;
}

.swatch-card {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 20px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.07);
}

.swatch-glow {
  border-color: rgba(var(--c-rgb), 0.4);
  box-shadow: 0 0 40px -12px rgba(var(--c-rgb), 0.5);
}

.swatch-chip {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  border: 1px solid rgba(255, 255, 255, 0.25);
  flex-shrink: 0;
}

.swatch-glow .swatch-chip {
  box-shadow: 0 0 18px rgba(var(--c-rgb), 0.7);
}

.swatch-hex {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 1px;
}

.swatch-name {
  margin-top: 4px;
  font-size: 12px;
  color: #9a9ab0;
}

/* ---------- 特色卡片 ---------- */
.traits {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0 32px 24px;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 28px;
}

.trait-card {
  padding: 32px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
  transition:
    transform 0.35s cubic-bezier(0.22, 1, 0.36, 1),
    border-color 0.35s ease,
    box-shadow 0.35s ease;
}

.trait-card:hover {
  transform: translateY(-6px);
  border-color: rgba(var(--c-rgb), 0.3);
  box-shadow: 0 30px 80px -24px rgba(var(--c-rgb), 0.4);
}

.trait-title {
  font-size: 17px;
  font-weight: 700;
  margin-bottom: 14px;
  background: linear-gradient(135deg, var(--c-light), var(--c-deep));
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.trait-desc {
  color: #9a9ab0;
  font-size: 14px;
  line-height: 1.8;
}

/* ---------- 互动乐器 ---------- */
.instr-sec {
  max-width: 1080px;
  margin: 0 auto;
  padding: 0 32px 48px;
}

/* 钢琴 */
.piano {
  display: flex;
  justify-content: center;
  gap: 6px;
  padding: 24px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
}

.piano-key {
  position: relative;
  width: 64px;
  height: 180px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-bottom: 4px solid rgba(var(--c-rgb), 0.45);
  border-radius: 8px 8px 12px 12px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.09), rgba(255, 255, 255, 0.03));
  cursor: pointer;
  transition:
    background 0.2s ease,
    box-shadow 0.25s ease,
    border-color 0.25s ease;
  touch-action: manipulation;
}

.piano-key:hover {
  background: linear-gradient(180deg, rgba(var(--c-rgb), 0.12), rgba(255, 255, 255, 0.04));
}

.piano-key.active {
  background: linear-gradient(180deg, rgba(var(--c-rgb), 0.4), rgba(var(--c-rgb), 0.12));
  border-bottom-color: var(--c-deep);
  box-shadow:
    0 0 26px rgba(var(--c-rgb), 0.55),
    inset 0 -14px 22px -14px rgba(var(--c-rgb), 0.7);
}

@media (max-width: 720px) {
  .piano-key {
    width: 40px;
    height: 130px;
  }
}

.key-note {
  position: absolute;
  bottom: 12px;
  left: 0;
  right: 0;
  font-size: 13px;
  color: #9a9ab0;
}

.piano-key.active .key-note {
  color: var(--c-light);
}

/* 吉他/贝斯弦床 */
.strings {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 28px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.08);
  backdrop-filter: blur(12px);
}

.string-bar {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 10px 18px;
  border: none;
  border-radius: 12px;
  background: transparent;
  cursor: pointer;
  transition: background 0.2s ease;
}

.string-bar:hover {
  background: rgba(255, 255, 255, 0.04);
}

.string-label {
  width: 22px;
  font-size: 14px;
  font-weight: 700;
  color: #9a9ab0;
  text-align: center;
}

/* 弦：细线 + 主题色光晕，按下/发声时整根点亮 */
.string-line {
  flex: 1;
  height: 3px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.14);
  box-shadow: none;
  transition:
    background 0.2s ease,
    box-shadow 0.25s ease;
}

.string-bar.active .string-line {
  background: linear-gradient(90deg, var(--c-light), var(--c-deep));
  box-shadow: 0 0 16px rgba(var(--c-rgb), 0.7);
}

.string-bar.active .string-label {
  color: var(--c-light);
}

.instr-hint {
  margin-top: 16px;
  text-align: center;
  font-size: 12px;
  color: #9a9ab0;
  /* 提示语直接压在 KV 画面上 */
  text-shadow: 0 1px 10px rgba(11, 11, 20, 0.9);
}

/* 音频可视化频谱 */
.viz {
  display: block;
  width: 100%;
  height: 80px;
  margin-top: 14px;
  opacity: 0.9;
}

/* ---------- 滚动横幅 ---------- */
.marquee {
  overflow: hidden;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  padding: 18px 0;
  margin-top: 12px;
}

.marquee-track {
  display: flex;
  width: max-content;
  animation: marquee 36s linear infinite;
}

.marquee-content {
  white-space: nowrap;
  font-size: 14px;
  letter-spacing: 2px;
  color: #55556e;
}

/* ---------- 页脚 ---------- */
.footer {
  text-align: center;
  padding: 32px 0 40px;
  color: #55556e;
  font-size: 12px;
}

.footer a {
  color: #9a9ab0;
  text-decoration: none;
  transition: color 0.2s ease;
}

.footer a:hover {
  color: var(--c-light);
}

/* ---------- 回到顶部 ---------- */
.back-top {
  position: fixed;
  right: 28px;
  bottom: 28px;
  width: 44px;
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  border: 1px solid rgba(var(--c-rgb), 0.4);
  background: rgba(11, 11, 20, 0.6);
  backdrop-filter: blur(8px);
  color: var(--c-light);
  cursor: pointer;
  transition:
    transform 0.25s ease,
    box-shadow 0.25s ease;
  z-index: 10;
}

.back-top:hover {
  transform: translateY(-4px);
  box-shadow: 0 0 24px rgba(var(--c-rgb), 0.5);
}

/* ---------- 滚动入场动画（onMounted 挂 reveal-ready 后才隐藏，避免无 JS 时内容不可见） ---------- */
.reveal-ready .reveal {
  opacity: 0;
  transform: translateY(24px);
  transition:
    opacity 0.7s ease,
    transform 0.7s cubic-bezier(0.22, 1, 0.36, 1);
}

.reveal-ready .reveal.in {
  opacity: 1;
  transform: translateY(0);
}

/* ---------- 动画 ---------- */
@keyframes marquee {
  from {
    transform: translateX(0);
  }

  to {
    transform: translateX(-50%);
  }
}

/* 尊重系统减弱动效设置 */
@media (prefers-reduced-motion: reduce) {
  .symbol,
  .symbol-sub,
  .beam,
  .mix-result,
  .marquee-track,
  .t-theme,
  .hero-char,
  .aurora .a {
    animation: none;
  }

  /* 逐字入场禁用时保持可见 */
  .hero-char {
    opacity: 1;
  }

  .cursor-glow,
  .bursts {
    display: none;
  }

  .firefly {
    animation: none;
    opacity: 0.5;
  }

  .trait-card {
    transition: none;
  }

  .trait-card:hover {
    transform: none;
  }

  .art-panel {
    transform: none;
    transition: none;
  }

  .kv-img {
    transition: none;
  }

  .kv-panel:hover .kv-img {
    transform: none;
  }

  .kv-parallax {
    transform: none !important;
  }

  .reveal {
    opacity: 1 !important;
    transform: none !important;
  }
}
</style>
