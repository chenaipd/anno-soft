<script setup lang="ts">
// 全页背景：五团色极光星野（深空底 + 应援色光晕 + 星点），Gallery / Cards 等暗色全屏页共用。
// 光晕用 radial-gradient 自带柔边，不叠 filter:blur，动画只动 transform/opacity（GPU 合成层）。
defineProps<{ colors: string[] }>()
</script>

<template>
  <div class="page-bg" aria-hidden="true">
    <i
      v-for="(color, i) in colors"
      :key="i"
      class="aurora"
      :class="`aurora-${i}`"
      :style="{ '--a': color }"
    ></i>
    <i class="stars"></i>
    <i class="stars stars-far"></i>
  </div>
</template>

<style scoped>
.page-bg {
  position: fixed;
  inset: 0;
  overflow: hidden;
  background: linear-gradient(180deg, #05050e 0%, #0a0a1a 45%, #070712 100%);
  z-index: -1;
}

.aurora {
  position: absolute;
  width: 46vw;
  height: 46vw;
  border-radius: 50%;
  background: radial-gradient(circle, var(--a) 0%, transparent 68%);
  opacity: 0.26;
  will-change: transform;
}

.aurora-0 { top: -14%; left: -8%; animation: drift-a 46s ease-in-out infinite alternate; }
.aurora-1 { top: 4%; right: -16%; animation: drift-b 58s ease-in-out infinite alternate; }
.aurora-2 { top: 34%; left: -14%; animation: drift-c 64s ease-in-out infinite alternate; }
.aurora-3 { bottom: -12%; right: -10%; animation: drift-b 52s ease-in-out infinite alternate-reverse; }
.aurora-4 { bottom: 6%; left: 26%; animation: drift-a 70s ease-in-out infinite alternate-reverse; }

@keyframes drift-a {
  from { transform: translate3d(0, 0, 0) scale(1); }
  to { transform: translate3d(9vw, 6vh, 0) scale(1.15); }
}

@keyframes drift-b {
  from { transform: translate3d(0, 0, 0) scale(1.1); }
  to { transform: translate3d(-8vw, -5vh, 0) scale(0.94); }
}

@keyframes drift-c {
  from { transform: translate3d(0, 0, 0) scale(0.95); }
  to { transform: translate3d(6vw, -7vh, 0) scale(1.12); }
}

/* 星点：两层疏密不同的平铺 pattern，整层 opacity 呼吸即闪烁 */
.stars {
  position: absolute;
  inset: 0;
  background-image:
    radial-gradient(1px 1px at 25px 35px, rgba(255, 255, 255, 0.75) 50%, transparent 51%),
    radial-gradient(1px 1px at 160px 90px, rgba(255, 255, 255, 0.45) 50%, transparent 51%),
    radial-gradient(1.5px 1.5px at 90px 180px, rgba(255, 255, 255, 0.65) 50%, transparent 51%),
    radial-gradient(1px 1px at 220px 210px, rgba(255, 255, 255, 0.35) 50%, transparent 51%);
  background-size: 260px 260px;
  animation: twinkle 7s ease-in-out infinite alternate;
}

.stars-far {
  background-size: 420px 420px;
  opacity: 0.55;
  animation-duration: 11s;
  animation-delay: -3s;
}

@keyframes twinkle {
  from { opacity: 0.4; }
  to { opacity: 0.9; }
}

@media (prefers-reduced-motion: reduce) {
  .aurora,
  .stars {
    animation: none;
  }
}
</style>
