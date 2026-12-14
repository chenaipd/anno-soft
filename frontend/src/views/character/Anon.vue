<script setup lang="ts">
// 千早爱音主题页：BanG Dream! It's MyGO!!!!! 吉他手。
// 展示骨架在 CharacterShowcase.vue，本文件只提供配置。
// 资料整理自萌娘百科「千早爱音」条目（CC BY-NC-SA 4.0，页脚已署名）。
import CharacterShowcase from './CharacterShowcase.vue'
import type { ShowcaseConfig, ShowcaseTheme } from './showcase'

// 官方代表色 #FF8899
const theme: ShowcaseTheme = {
  light: '#ffc2cf',
  deep: '#ff8899',
  rgb: '255,136,153',
}

const config: ShowcaseConfig = {
  kicker: "BanG Dream! It's MyGO!!!!!",
  nameJp: '千早愛音',
  titleEn: 'CHIHAYA ANON — GUITAR',
  tagline: '想要闪耀，于是拿起拨片，把"想被看见"弹成声音。',
  symbol: 'pick', // 拨片（装饰意象）
  imgFileBase: 'anon',
  stats: [
    { value: '9.8', label: 'BIRTHDAY · 生日（处女座）' },
    { value: '160', unit: 'cm', label: 'HEIGHT · 身高' },
    { value: '#FF8899', color: true, label: 'IMAGE COLOR · 代表色' },
    { value: 'Guitar', label: 'POSITION · 担任' },
  ],
  profile: [
    { label: '乐队', value: 'MyGO!!!!!' },
    { label: '担任', value: 'Guitar' },
    { label: '生日', value: '9月8日 · 处女座' },
    { label: '身高', value: '160cm · 15岁' },
    { label: '代表色', value: '#FF8899', color: '#FF8899' },
    { label: '乐器', value: 'ESP ULTRATONE' },
  ],
  bio:
    'MyGO!!!!! 的吉他手，羽丘女子学园高中一年级学生。成绩优秀、精力充沛、品学兼优的优等生，' +
    '具备相当的交流力与行动力，初中时代就在班里极具人气，并且担任学生会长。' +
    '虽然有点爱慕虚荣和想出风头，但个性积极善良，关心他人，心思细腻，会为了朋友挺身而出。',
  about: {
    lead: '迷子でもいい、迷子でも進む。即使迷路，也要前行。',
    text:
      'MyGO!!!!! 由一群"迷路"的少女组成——每个人都曾在各自的路上停下，却选择再一次拿起乐器。' +
      '团名取自"迷子"（まいご，迷路的孩子），也是她们彼此相认的暗号。千早爱音正是其中最想"闪耀"的那一个。',
    note: '爱音负责乐队的社交账号运营以及服装设计；姓氏「千早」来自东京都丰岛区千早。声优：立石凛。',
  },
  extraCards: [
    {
      title: '吉他 · Guitar',
      desc:
        '初中时有过弹吉他的经验，但技术和经验稍显稚嫩，目前正在努力练习中。' +
        '使用的乐器是 ESP ULTRATONE——对她来说，吉他是"被看见"的方式，也是重新出发的证明。',
    },
    {
      title: '想要闪耀 · Shine',
      desc:
        '喜欢赶时髦，常常忍不住入手流行的东西。初中时曾是学生会长，入学羽丘后努力维持受人欢迎的形象——' +
        '但在 MyGO!!!!!，她学会的是不必完美也能站在舞台上。',
    },
    {
      title: '起名废 · ANON TOKYO',
      desc:
        '起名字的品味堪称爆炸级，却又是"ANON TOKYO"的创始人；听到凛凛子的夸奖后，' +
        '认为自己果然也有像队长的地方。喜欢的食物是烟熏三文鱼和水果三明治，讨厌梅干等酸的东西。',
    },
  ],
  showColorMix: false,
  mixLabel: '',
  colorCards: [
    { hex: '#FF8899', name: '官方代表色', glow: true },
    { hex: '#ffc2cf', name: '本页渐变浅端（基于官方色）' },
  ],
  instrument: 'guitar',
  instrumentHint: 'Web Audio 实时合成（标准调弦 E-A-D-G-B-E）· 点击琴弦试听，听一段她的扫弦',
  marquee: "MYGO!!!!! · CHIHAYA ANON · 迷子でもいい、迷子でも進む",
  sourceName: '萌娘百科 千早爱音 条目',
  sourceUrl: 'https://zh.moegirl.org.cn/%E5%8D%83%E6%97%A9%E7%88%B1%E9%9F%B3',
}
</script>

<template>
  <CharacterShowcase :config="config" :theme="theme" />
</template>
