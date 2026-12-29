/**
 * 演示模式纯前端资源生成器：
 * - SVG 矢量插画（用于生图画廊与表情包预览，零外链、零版权与隐私风险）
 * - PCM WAV 合成音频（用于语音试听与点唱台播放，离线秒开）
 */

function escapeXml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;')
}

/** 生成用于生图画廊展示的赛博/霓虹矢量艺术图（1:1 构图，适配方卡缩略图与灯箱大图） */
export function buildDemoArtSvg(title: string, subtitle: string, palette: [string, string, string]): string {
  const [c1, c2, c3] = palette
  const safeTitle = escapeXml(title.slice(0, 22))
  const safeSub = escapeXml(subtitle.slice(0, 32))
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 600 600" width="600" height="600">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#0b0d17"/>
      <stop offset="55%" stop-color="${c1}" stop-opacity="0.34"/>
      <stop offset="100%" stop-color="#0d1324"/>
    </linearGradient>
    <radialGradient id="orb1" cx="28%" cy="30%" r="48%">
      <stop offset="0%" stop-color="${c2}" stop-opacity="0.72"/>
      <stop offset="100%" stop-color="${c2}" stop-opacity="0"/>
    </radialGradient>
    <radialGradient id="orb2" cx="74%" cy="66%" r="46%">
      <stop offset="0%" stop-color="${c3}" stop-opacity="0.68"/>
      <stop offset="100%" stop-color="${c3}" stop-opacity="0"/>
    </radialGradient>
    <linearGradient id="wave" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0%" stop-color="${c2}"/>
      <stop offset="100%" stop-color="${c3}"/>
    </linearGradient>
  </defs>
  <rect width="600" height="600" fill="url(#bg)"/>
  <rect width="600" height="600" fill="url(#orb1)"/>
  <rect width="600" height="600" fill="url(#orb2)"/>
  <g stroke="rgba(255,255,255,0.06)" stroke-width="1">
    <path d="M0 120H600M0 240H600M0 360H600M0 480H600M120 0V600M240 0V600M360 0V600M480 0V600"/>
  </g>
  <circle cx="300" cy="235" r="112" fill="none" stroke="url(#wave)" stroke-width="2.5" stroke-opacity="0.78"/>
  <circle cx="300" cy="235" r="76" fill="rgba(255,255,255,0.05)" stroke="${c2}" stroke-opacity="0.55" stroke-dasharray="6 8"/>
  <path d="M55 375 C 155 300, 235 415, 325 345 C 415 280, 485 380, 545 320" fill="none" stroke="url(#wave)" stroke-width="4" stroke-linecap="round"/>
  <path d="M55 398 C 165 335, 250 438, 340 368 C 430 302, 495 402, 545 352" fill="none" stroke="rgba(255,255,255,0.22)" stroke-width="2" stroke-linecap="round"/>
  <g fill="rgba(255,255,255,0.74)">
    <circle cx="130" cy="138" r="2.2"/><circle cx="185" cy="96" r="1.6"/>
    <circle cx="468" cy="126" r="2.5"/><circle cx="418" cy="88" r="1.5"/>
    <circle cx="512" cy="186" r="2"/><circle cx="96" cy="222" r="1.8"/>
  </g>
  <rect x="42" y="458" width="516" height="94" rx="18" fill="rgba(10,12,22,0.76)" stroke="rgba(255,255,255,0.14)"/>
  <text x="300" y="498" text-anchor="middle" fill="#f8fafc" font-size="22" font-weight="700" font-family="-apple-system,BlinkMacSystemFont,Segoe UI,PingFang SC,sans-serif">${safeTitle}</text>
  <text x="300" y="528" text-anchor="middle" fill="#94a3b8" font-size="13.5" font-family="-apple-system,BlinkMacSystemFont,Segoe UI,PingFang SC,sans-serif">DEMO · ${safeSub}</text>
</svg>`
}

/** 生成用于表情库展示的矢量表情卡片 */
export function buildDemoStickerSvg(emoji: string, caption: string, accent: string): string {
  const safeCaption = escapeXml(caption)
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 280 280" width="280" height="280">
  <defs>
    <linearGradient id="sb" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#141827"/>
      <stop offset="100%" stop-color="#0d111d"/>
    </linearGradient>
    <radialGradient id="sg" cx="50%" cy="40%" r="55%">
      <stop offset="0%" stop-color="${accent}" stop-opacity="0.34"/>
      <stop offset="100%" stop-color="${accent}" stop-opacity="0"/>
    </radialGradient>
  </defs>
  <rect width="280" height="280" rx="28" fill="url(#sb)"/>
  <rect width="280" height="280" rx="28" fill="url(#sg)"/>
  <rect x="8" y="8" width="264" height="264" rx="22" fill="none" stroke="${accent}" stroke-opacity="0.45" stroke-width="2"/>
  <text x="140" y="138" text-anchor="middle" font-size="74">${escapeXml(emoji)}</text>
  <rect x="44" y="192" width="192" height="44" rx="22" fill="rgba(255,255,255,0.08)" stroke="${accent}" stroke-opacity="0.5"/>
  <text x="140" y="220" text-anchor="middle" fill="#f8fafc" font-size="18" font-weight="700" font-family="-apple-system,BlinkMacSystemFont,PingFang SC,sans-serif">${safeCaption}</text>
</svg>`
}

export function svgToBlobUrl(svg: string): string {
  const blob = new Blob([svg], { type: 'image/svg+xml;charset=utf-8' })
  return URL.createObjectURL(blob)
}

export function svgToDataUrl(svg: string): string {
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`
}

/** 合成柔和的五声音阶电子风铃 WAV（16-bit PCM），返回 Uint8Array */
export function buildDemoChimeWav(notes: number[] = [523.25, 659.25, 783.99, 1046.5]): Uint8Array {
  const sampleRate = 22050
  const noteSec = 0.42
  const totalSec = notes.length * noteSec + 0.35
  const numSamples = Math.floor(sampleRate * totalSec)
  const dataSize = numSamples * 2
  const buffer = new ArrayBuffer(44 + dataSize)
  const view = new DataView(buffer)

  const writeStr = (offset: number, s: string) => {
    for (let i = 0; i < s.length; i++) view.setUint8(offset + i, s.charCodeAt(i))
  }

  writeStr(0, 'RIFF')
  view.setUint32(4, 36 + dataSize, true)
  writeStr(8, 'WAVE')
  writeStr(12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true) // PCM
  view.setUint16(22, 1, true) // mono
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, sampleRate * 2, true)
  view.setUint16(32, 2, true)
  view.setUint16(34, 16, true)
  writeStr(36, 'data')
  view.setUint32(40, dataSize, true)

  for (let i = 0; i < numSamples; i++) {
    const t = i / sampleRate
    let sample = 0
    for (let n = 0; n < notes.length; n++) {
      const start = n * noteSec
      const local = t - start
      if (local < 0 || local > 0.75) continue
      const freq = notes[n]
      const env = Math.min(1, local / 0.02) * Math.exp(-local * 4.5)
      sample +=
        env *
        (Math.sin(2 * Math.PI * freq * local) * 0.28 +
          Math.sin(2 * Math.PI * freq * 2 * local) * 0.08)
    }
    const clamped = Math.max(-0.95, Math.min(0.95, sample))
    view.setInt16(44 + i * 2, Math.round(clamped * 32767), true)
  }

  return new Uint8Array(buffer)
}

export function bytesToBase64(bytes: Uint8Array): string {
  let binary = ''
  const chunk = 0x8000
  for (let i = 0; i < bytes.length; i += chunk) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunk))
  }
  return btoa(binary)
}

export function buildDemoChimeBlobUrl(notes?: number[]): string {
  const bytes = buildDemoChimeWav(notes)
  const blob = new Blob([bytes.buffer as ArrayBuffer], { type: 'audio/wav' })
  return URL.createObjectURL(blob)
}
