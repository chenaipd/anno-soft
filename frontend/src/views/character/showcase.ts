// 角色展示页共享配置类型（CharacterShowcase.vue 的 props）
export interface ShowcaseProfile {
  label: string
  value: string
  color?: string
}

export interface ShowcaseStat {
  value: string
  unit?: string
  color?: boolean
  label: string
}

export interface ShowcaseCard {
  title: string
  desc: string
}

export interface ShowcaseColorCard {
  hex: string
  name: string
  glow?: boolean
}

export type ShowcaseSymbol = 'diamond' | 'pick' | 'note'

export type ShowcaseInstrument = 'piano' | 'guitar' | 'bass'

export interface ShowcaseConfig {
  kicker: string
  nameJp: string
  titleEn: string
  tagline: string
  symbol: ShowcaseSymbol
  imgFileBase: string // 立绘文件名（不含扩展名），如 'hotaru'
  stats: ShowcaseStat[]
  profile: ShowcaseProfile[]
  bio: string
  about: { lead: string; text: string; note?: string }
  extraCards: ShowcaseCard[]
  showColorMix: boolean // 是否显示 RGB 加法混色光束面板
  mixLabel: string
  colorCards: ShowcaseColorCard[]
  instrument: ShowcaseInstrument
  instrumentHint: string
  marquee: string
  sourceName: string
  sourceUrl: string
  bandKv?: { src: string; caption?: string } // 乐队主视觉图（可选展示区）
}

// 主题色：light/deep 为渐变两端，rgb 为辉光 rgba 三元组
export interface ShowcaseTheme {
  light: string
  deep: string
  rgb: string
}
