<script setup lang="ts">
// 长崎素世主题页：BanG Dream! It's MyGO!!!!! 贝斯手 / ex-CRYCHIC。
// 展示骨架在 CharacterShowcase.vue，本文件只提供配置。
// 资料整理自萌娘百科「长崎素世」条目（CC BY-NC-SA 4.0，页脚已署名）。
// 注意：官方代表色为 #FFDD88（淡黄），并非同人常用的蓝色系。
import CharacterShowcase from './CharacterShowcase.vue'
import type { ShowcaseConfig, ShowcaseTheme } from './showcase'

// 官方代表色 #FFDD88
const theme: ShowcaseTheme = {
  light: '#ffe9b8',
  deep: '#eeb457',
  rgb: '255,221,136',
}

const config: ShowcaseConfig = {
  kicker: "BanG Dream! It's MyGO!!!!! · ex-CRYCHIC",
  nameJp: '長崎そよ',
  titleEn: 'NAGASAKI SOYO — BASS',
  tagline: '低音是她温柔的部分，也是她清醒的部分。',
  symbol: 'note', // 音符（装饰意象）
  imgFileBase: 'soyo',
  stats: [
    { value: '5.27', label: 'BIRTHDAY · 生日（双子座）' },
    { value: '162', unit: 'cm', label: 'HEIGHT · 身高' },
    { value: '#FFDD88', color: true, label: 'IMAGE COLOR · 代表色' },
    { value: 'Bass', label: 'POSITION · 担任' },
  ],
  profile: [
    { label: '乐队', value: 'MyGO!!!!! / ex-CRYCHIC' },
    { label: '担任', value: 'Bass' },
    { label: '生日', value: '5月27日 · 双子座' },
    { label: '身高', value: '162cm · 16岁' },
    { label: '代表色', value: '#FFDD88', color: '#FFDD88' },
    { label: '乐器', value: 'ESP GB' },
  ],
  bio:
    '月之森女子学园高中一年级学生，在吹奏乐部司职低音提琴，并先后担任过乐队 CRYCHIC 和 MyGO!!!!! 的贝斯手。' +
    '如同具有安稳气氛的大姐姐一般的存在，经常被周围的人所依赖，' +
    '不过在和 MyGO!!!!! 队友在一起的时候，会露出平时不会示人的那一面。',
  about: {
    lead: '维系乐队的，往往是沉默的那根弦。',
    text:
      'CRYCHIC 突然解散后，素世带着无处安放的执念回到乐队的世界。在 MyGO!!!!!，' +
      '她起初仍想"复原"过去的四个人，最终却学会了和眼前这群"迷子"一起向前。' +
      '贝斯的低音不再托着回忆，而是托着现在。',
    note:
      'CRYCHIC 时期使用指弹，MyGO!!!!! 时期大多使用拨片；原名一之濑爽世，随母姓改姓长崎——' +
      '姓氏来自东京都丰岛区长崎。声优：小日向美香。',
  },
  extraCards: [
    {
      title: '贝斯 · Bass',
      desc:
        '月之森吹奏乐部的低音提琴手出身，CRYCHIC 时期指弹、MyGO!!!!! 时期大多使用拨片，' +
        '使用的乐器是 ESP GB。不抢眼，却托住整个乐队的低音。',
    },
    {
      title: '大姐姐 · Glass',
      desc:
        '温柔可靠、常被依赖，思考或慌神时会拨弄指尖，思考重要事情时会摆出"碇司令"手势；' +
        'MyGO!!!!! 动画中造梗能力最强的角色。喜欢的食物是蔬菜通心粉汤，也经常喝红茶，讨厌内脏之类的口感。',
    },
    {
      title: '复原与前行 · Forward',
      desc:
        '从"想回到过去"到"想留在这里"，素世的转变是 MyGO!!!!! 故事里最安静也最重的一段低音。',
    },
  ],
  showColorMix: false,
  mixLabel: '',
  colorCards: [
    { hex: '#FFDD88', name: '官方代表色', glow: true },
    { hex: '#eeb457', name: '本页渐变深端（基于官方色）' },
  ],
  instrument: 'bass',
  instrumentHint: 'Web Audio 实时合成（四弦 E-A-D-G）· 点击琴弦试听，托住整支乐队的那个声部',
  marquee: 'MYGO!!!!! · NAGASAKI SOYO · 維系樂隊的，是沉默的那根弦',
  sourceName: '萌娘百科 长崎素世 条目',
  sourceUrl: 'https://zh.moegirl.org.cn/%E9%95%BF%E5%B4%8E%E7%B4%A0%E4%B8%96',
}
</script>

<template>
  <CharacterShowcase :config="config" :theme="theme" />
</template>
