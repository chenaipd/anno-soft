<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    percent: number
    size?: number
    stroke?: number
    tone?: string
  }>(),
  { size: 76, stroke: 7, tone: 'cyan' },
)

const safePercent = computed(() => {
  const n = Number(props.percent)
  if (!Number.isFinite(n)) return 0
  return Math.max(0, Math.min(100, n))
})

const radius = computed(() => (props.size - props.stroke) / 2)
const circumference = computed(() => 2 * Math.PI * radius.value)
const dashOffset = computed(() => circumference.value * (1 - safePercent.value / 100))
const center = computed(() => props.size / 2)
</script>

<template>
  <span class="guard-ring" :class="`tone-${tone}`" :style="{ width: `${size}px`, height: `${size}px` }">
    <svg :width="size" :height="size" :viewBox="`0 0 ${size} ${size}`" aria-hidden="true">
      <circle
        class="ring-track"
        :cx="center"
        :cy="center"
        :r="radius"
        :stroke-width="stroke"
        fill="none"
      />
      <circle
        class="ring-bar"
        :cx="center"
        :cy="center"
        :r="radius"
        :stroke-width="stroke"
        fill="none"
        :stroke-dasharray="circumference"
        :stroke-dashoffset="dashOffset"
      />
    </svg>
    <span class="ring-center">
      <slot />
    </span>
  </span>
</template>

<style scoped>
.guard-ring {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

svg {
  transform: rotate(-90deg);
  overflow: visible;
}

.ring-track {
  stroke: rgba(255, 255, 255, 0.08);
}

.ring-bar {
  stroke: var(--ring-color, #6ec6e8);
  stroke-linecap: round;
  transition: stroke-dashoffset 0.7s cubic-bezier(0.4, 0, 0.2, 1), stroke 0.3s ease;
  filter: drop-shadow(0 0 5px var(--ring-glow, rgba(110, 198, 232, 0.45)));
}

.ring-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  line-height: 1.05;
}

.tone-ok {
  --ring-color: #4ade80;
  --ring-glow: rgba(74, 222, 128, 0.45);
}

.tone-cyan {
  --ring-color: #6ec6e8;
  --ring-glow: rgba(110, 198, 232, 0.45);
}

.tone-violet {
  --ring-color: #a78bfa;
  --ring-glow: rgba(167, 139, 250, 0.45);
}

.tone-warn {
  --ring-color: #fbbf24;
  --ring-glow: rgba(251, 191, 36, 0.45);
}

.tone-danger {
  --ring-color: #fb7185;
  --ring-glow: rgba(251, 113, 133, 0.55);
}

.tone-muted {
  --ring-color: #40405a;
  --ring-glow: transparent;
}
</style>
