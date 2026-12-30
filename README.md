<p align="center">
  <img src="docs/assets/anno-soft-banner.webp" alt="AnnoSoft — Spring Boot 4 / JDK 21 + Vue 3 全栈 AI 助手与 QQ 机器人平台" width="100%">
</p>

<h1 align="center">AnnoSoft</h1>

<p align="center">
  <strong>Spring Boot 4 / JDK 21 + Vue 3 全栈个人 AI 助手与 QQ 机器人平台</strong><br />
  Web 管理端 · AI 对话 &amp; RAG 知识库 · LLBot OneBot 11 · GPT-SoVITS 克隆语音 · AI 点唱 · 全模块 Starter 按开关启停
</p>

<p align="center">
  <a href="https://chenaipd.github.io/anno-soft/"><img src="https://img.shields.io/badge/Live_Demo-GitHub_Pages-dc2626?style=for-the-badge&labelColor=111827" alt="Live Demo"></a>
  <img src="https://img.shields.io/badge/JDK-21-1f2937?style=for-the-badge&labelColor=111827" alt="JDK 21">
  <img src="https://img.shields.io/badge/Spring_Boot-4.0-b91c1c?style=for-the-badge&labelColor=1f2937" alt="Spring Boot 4">
  <img src="https://img.shields.io/badge/Vue-3.5-374151?style=for-the-badge&labelColor=1f2937" alt="Vue 3">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-CC_BY--NC--SA_4.0-4b5563?style=for-the-badge&labelColor=111827" alt="License CC BY-NC-SA 4.0"></a>
</p>

<p align="center">
  <a href="#声明">声明</a> ·
  <a href="#核心能力">核心能力</a> ·
  <a href="#架构总览">架构总览</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#运行手册">运行手册</a> ·
  <a href="RAG-方案.md">RAG 方案</a>
</p>

---

AnnoSoft 是一个把 Web 管理端、AI 对话服务与 QQ 机器人装进同一个工程的全栈个人学习项目（Spring Boot 4 / JDK 21 + Vue 3），功能模块全部 starter 化、按开关启停。在线免密演示见 [GitHub Pages](https://chenaipd.github.io/anno-soft/)。

## 声明

### 一切开发旨在学习，请勿用于非法用途

- AnnoSoft 是个人学习项目，完全免费且开放源代码，仅供学习与技术交流，不支持任何商业用途
- QQ 机器人通过个人 QQ 号接入（OneBot 11 协议端 LLBot direct 纯协议），存在风控 / 封号风险：请使用小号、低调使用、遵守平台规则
- 角色立绘、卡面、语音参考音频等版权素材不随仓库分发，请自行准备合法持有的素材
- 请勿将本项目用于任何非法用途，使用者需自行承担由此产生的一切后果

## 架构总览

```mermaid
flowchart LR
    subgraph Client["前端与演示入口"]
        WebUI["Vue 3 管理端 (Vite / 5173)"]
        Pages["GitHub Pages 演示页 (Mock 沙箱)"]
    end

    subgraph Backend["Spring Boot 4 / JDK 21 虚拟线程 (8080 · Starter 开关启停)"]
        Core["Web / Auth / 配置中心 / SSE 实时推送"]
        AIRouter["AI 路由 (DeepSeek / Gemini / 火山方舟 / Ollama)"]
        Funnel1["1. 触发过滤 (@ / 回复 / 唤醒词 / 闲聊概率)"]
        Funnel2["2. 自保闸门 (冷却 / 分钟限流 / 日配额)"]
        Funnel3["3. AI 哨兵决策 (静默拦截 / 标记解析)"]
    end

    subgraph External["外部能力与存储"]
        LLBot["LLBot CLI (OneBot 11 / 3000)"]
        TTS["GPT-SoVITS 克隆语音 (9880)"]
        Sing["局域网歌声服务 (AI 点唱 / 9881)"]
        RAG["RAG 向量库 (Tika + bge-m3)"]
        Store["MySQL 8 + Redis"]
    end

    WebUI -->|"REST / SSE"| Core
    Pages -.->|"纯前端脱敏演示"| WebUI
    Core --> AIRouter
    Core --> Store

    LLBot -->|"HTTP POST 事件上报"| Funnel1
    Funnel1 --> Funnel2
    Funnel2 --> Funnel3
    Funnel3 --> AIRouter
    Funnel3 -->|"文字 / 表情 / 音乐卡 / 语音 / 点唱"| LLBot

    AIRouter -->|"knowledgeSearch 工具"| RAG
    Funnel3 -.->|"情绪语音合成 (失败降级文字)"| TTS
    Funnel3 -.->|"副歌定位 + B2 翻唱 (失败降级音卡)"| Sing
    Core -.->|"语音试听 / 点唱台"| TTS
    Core -.->|"点唱台"| Sing
    Funnel2 --> Store
```

## 核心能力

| 模块 | 关键能力 | 降级策略 |
|---|---|---|
| **Web 管理端** | JWT 认证、Dashboard 聚合、SSE AI 聊天、配置中心、实时群聊监看、决策追踪、Bot 沙箱、自保雷达、系统健康、语音/生图/点唱工坊、群聊洞察 | 版权素材缺图自动占位/渐变；Redis 离线时跳过在线会话管理 |
| **AI 服务** | Spring AI 多供应商路由、RAG 按需工具检索、免 Key Bing 搜网、群图视觉理解、`[DRAW]` AI 画图 | 闲聊零 Embedding 调用；画图支持 `local` 占位图与每群日上限防刷 |
| **QQ 机器人** | LLBot OneBot 11 纯协议直连、群聊三层漏斗、主动说话、情绪语音、表情跟发、`[MUSIC]` 音乐卡、`[SING]` AI 点唱、DB 热更新人格 | GPT-SoVITS 离线自动降级文字；点唱失败降级音乐卡片；支持 `dry-run` 演练 |
| **工程化 Starter** | `web / auth / redis / mybatis / onebot / rag / websearch` 全独立 Starter、JDK 21 虚拟线程、外部应用幂等自动拉起 | `anno.*` 开关按需启停，缺外部依赖自动降级不阻塞主服务启动 |

### Web 管理端
- 登录认证（JWT token，默认账号 `admin / admin123`，演示账号）
- Dashboard 聚合面板
- AI 聊天页：SSE 流式输出、markdown 渲染、多会话记录、对话模型可选（DeepSeek / Gemini 等，前端下拉切换）
- 配置中心：AI 端点 / 密钥 / 功能开关等在管理页在线修改（DB 覆盖 yml，阈值类改动需重启）
- 机器人管理：人格预设、群档案、表情库策展
- 实时群聊监看：SSE 推送新消息与决策徽标，按群时间线展示最近会话
- AI 决策追踪：触发过滤 → 自保闸门 → 闲聊节流 → AI 哨兵 → 发送出口逐步可视化（含耗时与 token）
- Bot 沙箱：模拟群消息走真实触发规则与 AI 决策，展示回复标记解析与实际下发提示词，只算不发不落库
- 自保雷达：每群发言 / 生图 / 音卡剩余额度环、冷却与限流倒计时、闲聊与主动说话节流状态实时监控（秒级跳动 + 4s 自动刷新）
- 系统健康：后端 / MySQL / Redis / OneBot / GPT-SoVITS / 点唱歌声服务 / RAG 体检灯，协议端 QQ 登录态与扫码二维码直接展示在页面（与后端控制台同步）
- 语音试听台：输入文本走生产 TTS 链路试听（GPT-SoVITS 克隆音色 + 情绪切换），只合成不发消息
- 生图画廊：查看落盘的生成图与 prompt，支持现场试画一张并加入画廊（local 占位图 / qwen 按配置）
- 点唱台：独立页面搜索网易云歌曲、选音色与高潮段参数，调用局域网台式机歌声服务一键生成 AI 翻唱，支持试听、下载与历史作品（与 bot `[SING]` 点唱共用同一歌声服务）
- 群聊洞察：时段热力图、消息趋势、活跃成员 Top、内容构成与近期决策结果分布
- 在线会话管理（在线列表 / 强制下线 / 滑动续期，需 Redis）
- 角色展示 / 卡面画廊页（版权素材不随仓库分发，缺图自动降级占位 / 渐变背景）

### AI 服务
- Spring AI + OpenAI 兼容协议，多供应商路由（DeepSeek / Gemini / 火山方舟 / Ollama 等）
- RAG 知识库：文档上传入库（Tika 解析 + 切块 + 向量化），Web 聊天与群聊 AI 均挂 `knowledgeSearch` 工具，模型自主决定查不查（闲聊零 embedding 调用）
- Web 搜索工具：模型遇到天气 / 新闻等实时问题可自行搜索（Bing 结果页解析，零成本无 key）
- 图像理解：群图片异步经视觉模型转述一句话进上下文，bot 才"看得懂"图
- AI 画图：回复带 `[DRAW:画面描述]` 标记时生成图片单独补发（本地占位 / 百炼千问生图，每群每日上限防刷）

### QQ 机器人
- 通过 OneBot 11 协议端（LLBot CLI direct 纯协议模式，不注入官方 QQ 客户端）用个人 QQ 号本地登录接入
- 私聊：AI 自动回复，上下文 16 条 / 30 分钟，限流 10 次/分钟
- 群聊三层漏斗：触发过滤（@ / 被回复 / 唤醒词 / 闲聊概率插话）→ 自保闸门（冷却 / 分钟限流 / 每日配额）→ AI 哨兵决策（不值得回应就沉默）
- 主动说话：定时唤醒 + 概率 + 静默时段三重节流，群里有人聊才像真人一样插话
- 语音回复：GPT-SoVITS（本机部署，克隆音色 + 情绪），AI 按回复心情自选情绪，合成前切换对应情绪的参考音频；日语语音自动翻译补发中文字幕；TTS 失败自动降级文字
- 表情跟发：从群消息自动收集表情，新鲜度窗口内加权跟发
- 音乐分享：回复带 `[MUSIC:歌名 歌手]` 标记时搜网易云取歌曲 id，经音卡签名服务补发可播放音乐卡片（群聊/私聊通用，每群每日上限防刷）；群友分享的音乐卡片也会还原歌名进上下文
- 点唱：回复带 `[SING:歌名 歌手|秒数]` 标记（秒数可选 5~60，由 AI 控制，默认 30s）时搜网易云原曲、经 4 级级联定位副歌（本地缓存 → 网易云原生高潮 → LRC 重复歌词段 → Mac 本地 Chroma SSM → 能量扫描兜底）并统一吸附歌词句首（`-0.35s`），上传到局域网 Windows 台式机歌声服务（B2 链路：BS-RoFormer + Karaoke + DeReverb + Seed-VC 45 步 + 三轨混音）异步补发语音条；成品按歌/音色/时长缓存 `data/bot-songs/{voice}/{songId}-{duration}s.mp3`、副歌起点缓存 `data/bot-songs/chorus-cache.json`、每群每日上限，失败降级音乐卡片（群聊/私聊通用；`anno.sing.base-url` 留空=未启用）
- 人格与知识全在数据库：人格预设（`bot_ai_preset`）、群档案（`bot_group_profile`）、成员档案（`bot_group_member`）改库即时生效，无需重启
- 消息收发全量落库（`bot_message_log`，自动提取图片/语音/视频直链）
- 调试模式：指定群回复只打日志不真发，方便先观察再上线

### 工程
- 功能全部独立 starter（web / auth / redis / mybatis / onebot / rag / websearch），`anno.*` 开关启停，缺依赖自动降级不阻塞启动
- JDK 21 虚拟线程全局开启
- 外部应用自动拉起：后端就绪后后台拉起 OneBot 协议端（通用进程描述，换协议端只改 yml）/ GPT-SoVITS（幂等探测，不叠加进程）

## 环境要求

- JDK 21、Maven 3.9+
- Node.js 22+（前端）
- MySQL 8+、Redis
- LLBot CLI（协议端，纯协议 direct 模式，不依赖 QQ 客户端；仅 QQ 机器人功能需要）
- GPT-SoVITS 本地服务 + ffmpeg（仅语音回复功能需要，见下方「运行手册」）

## 快速开始

### 1. 初始化数据库

```sql
CREATE DATABASE anno_soft_onebot DEFAULT CHARSET utf8mb4;
```

QQ 机器人、RAG 知识库与配置中心共七张表的 DDL 见 [`docs/schema.sql`](docs/schema.sql)，自行执行；人格预设（`bot_ai_preset`）按需 INSERT。

### 2. 配置环境变量

密钥与敏感配置只从环境变量注入（不写进配置文件与代码）：

| 变量 | 说明 | 默认 |
|---|---|---|
| `AI_API_KEY` | DeepSeek 平台 key（platform.deepseek.com），AI 功能必填 | 无 |
| `AI_BASE_URL` | OpenAI 兼容端点 | `https://api.deepseek.com` |
| `AI_MODEL` | 模型名 | `deepseek-chat` |
| `GEMINI_API_KEY` | Gemini key（Web 聊天选 Gemini 模型时必填；国内直连不通，另配 `GEMINI_PROXY` 代理） | 无 |
| `EMBEDDING_API_KEY` | RAG 向量化 key（默认硅基流动 BAAI/bge-m3），知识库功能必填 | 无 |
| `MYSQL_PASSWORD` | 本地 MySQL 密码，机器人落库必填 | 无 |
| `ONEBOT_REPORT_TOKEN` / `ONEBOT_API_TOKEN` | 协议端两处 token（事件上报验签 / HTTP 服务鉴权），机器人必填 | 无 |
| `ANNO_BOT_QQ` | 机器人 QQ 号（LLBot direct 快速登录，自动拉起用） | `0`（不拉起） |
| `LLBOT_COMMAND` / `LLBOT_AUTH_TOKEN` | LLBot CLI 启动脚本绝对路径（`anno.autostart.bot.command`）/ LLBot 签名服务 Auth Token（auth.luckylillia.com 获取） | 空 / 空 |
| `ANNO_VOICE_ALL_GROUPS` | 语音全开群号列表（逗号分隔） | 空 |
| `ANNO_SOVITS_PACK_ROOT` / `ANNO_SOVITS_PYTHON` / `ANNO_SOVITS_BASE_DIR` | GPT-SoVITS 分享包根目录 / Python 解释器 / 仓库根（日语语音需要） | 空 / `python3` / 空 |
| `ANNO_SING_BASE_URL` / `ANNO_SING_TOKEN` | 点唱：台式机歌声服务地址（`http://<局域网IP>:9881`）/ 鉴权 token（对应台式机 `config.env` 的 `SING_API_TOKEN`） | 空 / 空 |
| `ANNO_NETEASE_COOKIE` | 网易云登录 Cookie（含 `MUSIC_U=...`，也可只填 `MUSIC_U` 的值）；点唱取原曲时解锁 VIP 歌曲播放地址，也可在配置中心「音乐分享」域填写 | 空 |
| `ANNO_JWT_SECRET` | JWT 签名密钥（>=32 字节），生产必改 | 开发占位值 |
| `IMAGEGEN_API_KEY` | 百炼生图 key（provider=qwen 时） | 无 |

> IDEA 启动的进程不读取 `~/.zshrc`，需在 Run Configuration → Environment variables 里配置上述变量。未配置时应用可正常启动，对应功能降级或报 401。

### 3. 启动后端（端口 8080）

```bash
mvn package -DskipTests
java -jar backend/anno-server/target/anno-server-*.jar
```

或 IDEA 直接运行 `AnnoServerApplication`。

数据库与 Redis 默认连本地（`localhost:3306/anno_soft_onebot`、`localhost:6379`），见 `backend/anno-server/src/main/resources/application.yml`。

### 4. 启动前端（端口 5173）

```bash
cd frontend
npm install
npm run dev
```

访问 <http://localhost:5173>，`/api` 自动代理到 8080，账号 `admin / admin123`（演示账号，接用户体系后替换）。

> 角色立绘/卡面/KV 等版权素材不随仓库分发：相关页面通过 `import.meta.glob` 加载本地素材，缺图自动降级为占位/渐变背景；自行持有素材时放入 `frontend/src/assets/` 对应目录即自动上屏。

### 5. 接入 QQ 机器人（可选）

默认协议端为 **LLBot CLI（direct 纯协议模式）**：不启动、不注入官方 QQ 客户端，对外提供 OneBot 11（HTTP 服务 3000 + HTTP POST 上报）。

<details>
<summary>展开：部署 LLBot CLI（macOS arm64 完整启动命令与配置）</summary>

1. 到 <https://auth.luckylillia.com> 获取签名服务 Auth Token（环境变量 `LLBOT_AUTH_TOKEN`，国内线路可选 `llbot.wumiao.wang`）
2. 下载 `LuckyLillia-CLI-macos-arm64.tar.xz`（[Releases](https://github.com/LuckyLilliaDev/LuckyLilliaBot/releases)）解压到固定目录，如 `~/apps/LuckyLillia`（v9.2.1 包内启动脚本为 `LuckyLillia.sh`，旧文档里叫 `start.sh`，以解压目录实际文件为准）；确保 3000 端口未被其他 OneBot 协议端占用
3. 首次在终端交互式启动并扫码登录机器人 QQ 号（首次无登录记录会转扫码；登录成功后凭据落盘，勾选自动登录）：

```bash
cd ~/apps/LuckyLillia
export AUTH_TOKEN='<你的 Auth Token>'
./LuckyLillia.sh \
  --plugin @luckylillia-dev/plugin-onebot11,@luckylillia-dev/plugin-ffmpeg \
  --ntqq-mode=direct --ntqq-account=<机器人QQ号> --ntqq-protocol=linux \
  --onebot-http-host=127.0.0.1 --onebot-http-port=3000 --onebot-http-token="$ONEBOT_API_TOKEN" \
  --onebot-http-post-url=http://127.0.0.1:8080/onebot/event --onebot-http-post-token="$ONEBOT_REPORT_TOKEN"
```

   WebUI：<http://127.0.0.1:3080>（首次打开设密码）。插件：`plugin-onebot11` 连带装 NTQQ 协议插件，`plugin-ffmpeg` 管语音/视频转码；传连接参数会自动建连并启用
   音乐卡签名地址在 LLBot 主配置 `bin/llbot/data/instances/<实例>/settings.json` 的 `musicCardSignUrl`（WebUI 可改，如 `https://ss.xingzhige.com/music_card/card`），**不能**用 `--plugin-config onebot11:...` 传（新版 onebot11 插件 schema 只认 `connect`）
4. 验证：`curl -H "Authorization: Bearer $ONEBOT_API_TOKEN" http://127.0.0.1:3000/get_login_info` 返回 `retcode=0`
5. 后端配置（重启生效）：
   - `anno.onebot.enabled: true`，两个 token 与 `api-base-url` 和上面一致，`anno.onebot.report-reply: no-content`（LLBot 回 204 跳过快速操作解析）
   - 自动拉起：`anno.autostart.bot.command` 填启动脚本绝对路径、`bot.enabled: true`（也可以不自动拉起，手动跑第 3 步命令）；配置中心「自动拉起」「OneBot 连接」域也可在线改
   - 群聊回复开关：`anno.onebot.group.enabled`（默认 true）

</details>

<details>
<summary>展开：更换 / 新增 OneBot 11 协议端（适配层 SOP）</summary>

后端只消费标准 OneBot 11 事件模型和规范化后的 CQ 码，协议端差异收口在 starter 的宽容层（`OneBotCqNormalizer` + `OneBotClient` 超集参数 + `report-reply` 开关）：

1. 起新协议端，配 HTTP 服务 + HTTP POST 上报，两个 token 填 `anno.onebot.*`；`anno.autostart.bot.*` 换成新协议端的进程描述（换协议端只改 yml，Java 不动）
2. 抓一条真实消息事件，对照 `raw_message` 的 CQ 参数形态：方言差异（参数别名 / 噪音参数）加进 `OneBotCqNormalizer` 并补一条单测样本
3. 冒烟 5 个动作：`send_group_msg` / `send_private_msg` / `get_forward_msg` / `get_image` / `get_login_info`
4. 功能回归：私聊、群 @ / 回复 / 唤醒词、表情收集+补发、语音、音乐卡、合并转发、视觉转述、画图、主动说话、成员档案
5. 协议端侧配置（登录签名服务、音乐卡签名 URL、ffmpeg 转码）不在代码里，按协议端文档配

</details>

## 运行手册

<details>
<summary>展开：日常启停顺序、GPT-SoVITS 启动与排障、协议端细节、语音角色切换</summary>

**启动顺序：后端 → GPT-SoVITS（要用语音时）→ OneBot 协议端 LLBot（最后）**。
协议端一起来就向上报地址推消息，后端没起会丢上报（不补投）；GPT-SoVITS 没就绪只会让语音临时降级文字，不影响启动顺序。

### 后端（端口 8080）

```bash
mvn package -DskipTests
java -jar backend/anno-server/target/anno-server-*.jar
```

（`AI_API_KEY` 等环境变量见快速开始第 2 步；终端启动会读取 `~/.zshrc`，IDEA 启动需在 Run Configuration 里配。）

### GPT-SoVITS 语音服务（端口 9880，语音功能需要）

启动（必须先 cd 到仓库根目录，api_v2 内部用相对路径加载配置与模型）：

```bash
cd <你的 GPT-SoVITS 仓库根目录> && \
<你的 Python 解释器路径> api_v2.py \
  -a 127.0.0.1 -p 9880 -c GPT_SoVITS/configs/tts_infer.yaml
```

- 启动到就绪约 20~40 秒（加载 MPS 模型）；日志出现 `Uvicorn running on http://127.0.0.1:9880` 即就绪
- 就绪探测：`curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:9880/docs` 输出 `200`
- 加载权重时日志出现大段 `_IncompatibleKeys(missing_keys=['enc_q...'])` 是正常现象，不是错误
- 首个合成请求含预热约 14 秒，之后热状态约 5 秒一条
- 停止：

```bash
pkill -f api_v2.py
```

- 没启动也不影响机器人文字回复：GPT-SoVITS 不在线时语音自动降级文字，服务恢复后下一条回复自动变回语音

### OneBot 协议端（LLBot，最后启动）

自动拉起开启（`anno.autostart.enabled` + `anno.autostart.bot.enabled`）时由后端拉起；手动启动即快速开始第 5 节第 3 步的命令。

- 日志：终端输出或 `data/autostart/llbot.log`（`anno.autostart.bot.log-name`）
- 需要扫码登录时，后端控制台会直接打印 WebUI 登录页地址、二维码图片路径、二维码网址与终端二维码；二维码过期自动刷新重打，连续过期停止刷新时会提示到 WebUI 登录页手动刷新；后端重启时若 LLBot 已在等待扫码，也会从日志恢复提示
- 启动后验证：`get_login_info` 返回 `retcode=0`；后端日志出现 `[自动拉起] 协议端自述: app_name=LLOneBot`
- 停止：终端 `Ctrl+C` 或 `pkill -f LuckyLillia`

### 语音角色切换

改 yml `anno.voice.character`（六角色：朋花 / 萤 / 凪 / 茉幌 / 枣 / 奏多，详见 `application.yml` 注释）后重启后端——新角色的参考音频、情绪列表、模型权重都会自动加载，无需动 GPT-SoVITS 侧。

</details>

## 使用要点

<details>
<summary>展开：功能开关、调人格、群聊调试、消息追溯、安全提醒</summary>

- 功能开关集中在 yml 的 `anno.*` 前缀下（web / auth / redis / mybatis / onebot / onebot.group），默认值与含义见 `application.yml` 内注释；也可在管理页配置中心在线修改（DB 覆盖 yml）。阈值类参数改动需重启，人格/知识类改数据库即时生效
- 调人格：改 `bot_ai_preset.system_prompt` 即改即生效；教它认识群里的人：`bot_group_member` 由群消息自动建档（名片/身份/活跃自动刷新），人工只需 `UPDATE` 补 `persona`（性格）与 `notes`（备注）；群整体的关系/话题维护在 `bot_group_profile`
- 群聊调试：`anno.onebot.group.dry-run-groups` 填入群号，该群回复只打日志不真发（落库 `status=dry_run`，限流/冷却不计数，可连续触发观察）
- 消息追溯：`bot_message_log` 收发全量记录，`media_urls` 含图片/语音/视频直链，`status` 区分 ok / limited / failed / dry_run
- 唤醒词：群聊默认唤醒词 `anno`（`anno.onebot.group.wake-words` 可改），群成员消息里包含即触发
- 日志：`com.annosoft` 包 DEBUG 已开，机器人链路日志较全，排障先看控制台
- 安全：MySQL 密码、JWT secret、协议端 token 等生产环境必须替换为环境变量注入，勿使用 yml 内 dev 默认值
- 风控提醒：个人 QQ 号接机器人存在封号风险，建议使用小号

</details>

## 端口速查

| 端口 | 用途 |
|---|---|
| 8080 | 后端 API |
| 5173 | 前端 dev server（/api 代理 8080） |
| 3000 | LLBot OneBot HTTP API（机器人消息收发） |
| 3080 | LLBot WebUI（机器人配置） |
| 9880 | GPT-SoVITS 语音合成（TTS） |

## 相关文档

- [`docs/schema.sql`](docs/schema.sql)：建表 DDL（机器人 / 知识库 / 配置中心，共七张表）
- [`RAG-方案.md`](RAG-方案.md)：RAG 知识库设计方案
- [GitHub Pages 在线演示](https://chenaipd.github.io/anno-soft/)：纯前端 Mock 沙箱展示页

## 许可证

本项目采用 [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/deed.zh-hans) 许可（法律全文见 [LICENSE](LICENSE)）：

- 署名：转载或衍生需注明来源于本仓库
- 非商业性使用：不得用于商业目的
- 相同方式共享：衍生作品须以相同许可证发布

© 2026 chenaipd

## 鸣谢

本项目建立在以下开源项目与服务之上，感谢它们的作者：

- [Spring Boot](https://spring.io/projects/spring-boot) / [Spring AI](https://spring.io/projects/spring-ai)：后端框架与 AI 接入
- [Vue.js](https://vuejs.org/)：前端框架
- [MyBatis-Plus](https://baomidou.com/)：ORM
- [LuckyLilliaBot（LLBot）](https://github.com/LuckyLilliaDev/LuckyLilliaBot)：OneBot 协议端
- [GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS)：少样本语音克隆
