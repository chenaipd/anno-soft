<script setup lang="ts">
// 汐见萤主题页：BanG Dream! OUR NOTES / MILLSAGE 键盘手兼主唱。
// 展示骨架在 CharacterShowcase.vue，本文件只提供配置。
// 资料整理自萌娘百科 MILLSAGE 条目（CC BY-NC-SA 4.0）。
import CharacterShowcase from './CharacterShowcase.vue'
import type { ShowcaseConfig, ShowcaseTheme } from './showcase'

// 官方代表色 #99FF99
const theme: ShowcaseTheme = {
  light: '#ccffcc',
  deep: '#5fd98a',
  rgb: '153,255,153',
}

const config: ShowcaseConfig = {
  kicker: "BanG Dream! OUR NOTES · MILLSAGE",
  nameJp: '汐見 螢',
  titleEn: 'SHIOMI HOTARU — KEYBOARD & VOCAL',
  tagline: '在仅有一次的人生中，祈愿幸福与祝福——她们今天也继续奏响音乐。',
  symbol: 'diamond', // 代表符号：钻星
  imgFileBase: 'hotaru',
  stats: [
    { value: '3.12', label: 'BIRTHDAY · 生日' },
    { value: '152', unit: 'cm', label: 'HEIGHT · 身高' },
    { value: '#99FF99', color: true, label: 'IMAGE COLOR · 代表色' },
    { value: 'Keys & Vocal', label: 'POSITION · 担任' },
  ],
  profile: [
    { label: '乐队', value: 'MILLSAGE' },
    { label: '担任', value: 'Keyboard & Vocal' },
    { label: '生日', value: '3月12日' },
    { label: '身高', value: '152cm' },
    { label: '代表色', value: '#99FF99', color: '#99FF99' },
  ],
  bio:
    '心地善良的音乐天才。自幼便在各项古典钢琴大赛中获奖无数，被誉为「乐坛的天使」。' +
    '性格纯真、情感丰富，但也有着不谙世事的一面。乐器型号未公开。',
  about: {
    lead: '追寻各自的"幸福"，奏响音乐的乐队。',
    text:
      '以键盘手兼主唱汐见萤为中心，凭借其天才般的歌唱与演奏为核心的乐队。' +
      '在仅有一次的人生中，祈愿能有幸福与祝福——怀揣着这份心愿，她们今天也继续奏响音乐。',
    note: '字标右上角的小图标包含成员应援色与一抹 #FFFF99，六种颜色均出自 RGB 色光三原色的加法混色示意；代表符号为钻星。',
  },
  extraCards: [
    {
      title: '千朵胸花 · Name',
      desc:
        '团名由泽海奏多命名，曾短暂使用过"Aqua Rapids"，后改定为 MILLSAGE——' +
        '由 mille（千）与 corsage（コサージュ，胸花）组合而成，即"千朵胸花"，代表将满载的幸福送给你。' +
        '（按词源，corsage 应拆解为 cors/corps-age 而非 cor-sage。）',
    },
    {
      title: '水之姓氏 · Kōtō',
      desc:
        '成员姓氏一说均来自东京都江东区。由于历史与地形原因，江东区内水系纵横，' +
        '姓氏皆与水有关：汐、泽、浜、泉——其中琴平较为特殊，源自印度的水神俱毗罗（クンビーラ）。' +
        '「汐见」一名疑似取自江东区汐见桥。',
    },
    {
      title: '歌与键 · Keys & Voice',
      desc:
        '企划中首次采用键盘手兼主唱的乐队配置。曲子的难度之高，连支援乐队现场演奏起来都很吃力——' +
        '汐见萤的每一次开口，都是这支乐队最不可替代的音色。',
    },
  ],
  showColorMix: true,
  mixLabel: 'R · G · B 三原色光 → 交汇处即成员应援色的出处',
  colorCards: [
    { hex: '#99FF99', name: '汐见萤 代表色', glow: true },
    { hex: '#FFFF99', name: '近似 泽海奏多 #FFFF88' },
  ],
  instrument: 'piano',
  instrumentHint: 'Web Audio 实时合成（C5–C6）· 点击琴键试听，如同她在舞台上落下的第一个音',
  marquee: 'MILLSAGE · mille corsage · 満載の幸福を、あなたへ · SHIOMI HOTARU',
  sourceName: '萌娘百科 MILLSAGE 条目',
  sourceUrl: 'https://zh.moegirl.org.cn/Millsage',
  // bandKv 主视觉图为版权素材，不随仓库分发；本地放入素材后可自行恢复该可选区块
}
</script>

<template>
  <CharacterShowcase :config="config" :theme="theme" />
</template>
