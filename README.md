<p align="center">
  <img src="docs/images/banner.jpg" alt="AnnoSoft" width="800">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/JDK-21-orange" alt="JDK 21">
  <img src="https://img.shields.io/badge/Spring%20Boot-4.0-6DB33F" alt="Spring Boot 4">
  <img src="https://img.shields.io/badge/Vue-3.5-4FC08D" alt="Vue 3">
  <img src="https://img.shields.io/badge/License-CC%20BY--NC--SA%204.0-lightgrey" alt="CC BY-NC-SA 4.0">
</p>

# AnnoSoft

AnnoSoft 是一个把 Web 管理端、AI 对话服务与 QQ 机器人装进同一个工程的全栈个人学习项目（Spring Boot 4 / JDK 21 + Vue 3），功能模块全部 starter 化、按开关启停。

做这个项目主要是为了学习：把传统后端那套（认证、会话、限流、落库）和 AI 应用那套（流式对话、工具调用、RAG、语音克隆）在一个工程里完整跑一遍。所以里面有不少"为了搞懂而做"的东西——群聊 AI 的三层决策漏斗、双 TTS 提供方的语言路由、改库即时生效的人格系统等等。功能首先服务于我的学习，其次才是一个真的能在群里聊天的机器人。

## 声明

### 一切开发旨在学习，请勿用于非法用途

- AnnoSoft 是个人学习项目，完全免费且开放源代码，仅供学习与技术交流，不支持任何商业用途
- QQ 机器人通过个人 QQ 号接入（NapCatQQ），存在风控 / 封号风险：请使用小号、低调使用、遵守平台规则
- 角色立绘、卡面、语音参考音频等版权素材不随仓库分发，请自行准备合法持有的素材
- 请勿将本项目用于任何非法用途，使用者需自行承担由此产生的一切后果

## 功能

### Web 管理端
- 登录认证（JWT token，默认账号 `admin / admin123`，演示账号）
- Dashboard 聚合面板
- AI 聊天页：SSE 流式输出、markdown 渲染、多会话记录、对话模型可选（DeepSeek / Gemini 等，前端下拉切换）
- 配置中心：AI 端点 / 密钥 / 功能开关等在管理页在线修改（DB 覆盖 yml，阈值类改动需重启）
- 机器人管理：人格预设、群档案、表情库策展
- 在线会话管理（在线列表 / 强制下线 / 滑动续期，需 Redis）
- 角色展示 / 卡面画廊页（版权素材不随仓库分发，缺图自动降级占位 / 渐变背景）

### AI 服务
- Spring AI + OpenAI 兼容协议，多供应商路由（DeepSeek / Gemini / 火山方舟 / Ollama 等）
- RAG 知识库：文档上传入库（Tika 解析 + 切块 + 向量化），Web 聊天与群聊 AI 均挂 `knowledgeSearch` 工具，模型自主决定查不查（闲聊零 embedding 调用）
- Web 搜索工具：模型遇到天气 / 新闻等实时问题可自行搜索（Bing 结果页解析，零成本无 key）
- 图像理解：群图片异步经视觉模型转述一句话进上下文，bot 才"看得懂"图
- AI 画图：回复带 `[DRAW:画面描述]` 标记时生成图片单独补发（本地占位 / 百炼千问生图，每群每日上限防刷）

### QQ 机器人
- 通过 NapCatQQ（OneBot 11 协议）用个人 QQ 号本地登录接入
- 私聊：AI 自动回复，上下文 16 条 / 30 分钟，限流 10 次/分钟
- 群聊三层漏斗：触发过滤（@ / 被回复 / 唤醒词 / 闲聊概率插话）→ 自保闸门（冷却 / 分钟限流 / 每日配额）→ AI 哨兵决策（不值得回应就沉默）
- 主动说话：定时唤醒 + 概率 + 静默时段三重节流，群里有人聊才像真人一样插话
- 语音回复：双 TTS 提供方 Edge（微软免费，中文）/ GPT-SoVITS（本机部署，克隆音色 + 情绪），按回复语言自动路由；AI 按回复心情自选情绪，合成前切换对应情绪的参考音频；日语语音自动翻译补发中文字幕
- 表情跟发：从群消息自动收集表情，新鲜度窗口内加权跟发
- 人格与知识全在数据库：人格预设（`bot_ai_preset`）、群档案（`bot_group_profile`）、成员档案（`bot_group_member`）改库即时生效，无需重启
- 消息收发全量落库（`bot_message_log`，自动提取图片/语音/视频直链）
- 调试模式：指定群回复只打日志不真发，方便先观察再上线

### 工程
- 功能全部独立 starter（web / auth / redis / mybatis / onebot / rag / websearch），`anno.*` 开关启停，缺依赖自动降级不阻塞启动
- JDK 21 虚拟线程全局开启
- 外部应用自动拉起：后端就绪后后台拉起 NapCat / GPT-SoVITS（幂等探测，不叠加进程）

## 环境要求

- JDK 21、Maven 3.9+
- Node.js 22+（前端）
- MySQL 8+、Redis
- QQ 桌面客户端 + NapCatQQ（仅 QQ 机器人功能需要）
- GPT-SoVITS 本地服务 + ffmpeg（仅语音回复功能需要，见下方「日常启停」）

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
| `EMBEDDING_API_KEY` | RAG 向量化 key（默认智谱 Embedding-3），知识库功能必填 | 无 |
| `MYSQL_PASSWORD` | 本地 MySQL 密码，机器人落库必填 | 无 |
| `ONEBOT_REPORT_TOKEN` / `ONEBOT_API_TOKEN` | NapCat WebUI 两处 token（上报验签 / 发消息），机器人必填 | 无 |
| `ANNO_BOT_QQ` | 机器人 QQ 号（自动拉起免扫码登录） | `0`（不拉起） |
| `ANNO_VOICE_ALL_GROUPS` | 语音全开群号列表（逗号分隔） | 空 |
| `ANNO_SOVITS_PACK_ROOT` / `ANNO_SOVITS_PYTHON` / `ANNO_SOVITS_BASE_DIR` | GPT-SoVITS 分享包根目录 / Python 解释器 / 仓库根（日语语音需要） | 空 / `python3` / 空 |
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

访问 http://localhost:5173，`/api` 自动代理到 8080，账号 `admin / admin123`（演示账号，接用户体系后替换）。

> 角色立绘/卡面/KV 等版权素材不随仓库分发：相关页面通过 `import.meta.glob` 加载本地素材，缺图自动降级为占位/渐变背景；自行持有素材时放入 `frontend/src/assets/` 对应目录即自动上屏。

### 5. 接入 QQ 机器人（可选）

1. 安装 NapCatQQ（官方 GitHub Releases 一键包），用它登录机器人 QQ 小号
2. NapCat WebUI（http://localhost:6099）网络配置两处，token 相互独立、各自自动生成：
   - HTTP 服务器：监听端口 3000 → 其 token 填入 yml 的 `anno.onebot.api-token`
   - HTTP 客户端：上报地址 `POST http://127.0.0.1:8080/onebot/event` → 其 token 填入 `anno.onebot.report-token`
3. yml 打开 `anno.onebot.enabled: true` 并重启后端
4. 群聊回复开关：`anno.onebot.group.enabled`（默认 true）

## 日常启停（运行手册）

<details>
<summary>展开：启动顺序、GPT-SoVITS / NapCat 启动细节、语音角色切换</summary>

**启动顺序：后端 → GPT-SoVITS（要用语音时）→ NapCat（最后）**。
NapCat 一起来就向上报地址推消息，后端没起会丢上报（不补投）；GPT-SoVITS 没就绪只会让语音临时降级文字，不影响启动顺序。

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

### NapCat / QQ（最后启动）

必须带 `NAPCAT_DISABLE_MULTI_PROCESS=1` 环境变量——否则 NapCat 会跑在 QQ 的子进程里，macOS 的库校验拒绝加载它的原生插件（FFmpeg/协议组件全部加载失败），语音发送会静默降级成文字：

```bash
NAPCAT_DISABLE_MULTI_PROCESS=1 '/Applications/QQ.app/Contents/MacOS/QQ' --no-sandbox -q <机器人QQ号>
```

- `-q <机器人QQ号>`：快速登录机器人 QQ 号（免扫码）
- 启动后验证：终端日志出现 `[FFmpeg] ✓ 使用 Native Addon 适配器`；若看到 `FFmpeg Native Addon 加载失败` = 忘了带环境变量，退出重开
- 停止：在运行它的终端按 `Ctrl+C`（或另开终端执行 `pkill -f "QQ.app/Contents/MacOS/QQ"`）
- 注意：不要同时启动第二个 QQ 实例（包括临时测试），同一账号会被顶下线（KickedOffLine）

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
- 安全：MySQL 密码、JWT secret、NapCat token 等生产环境必须替换为环境变量注入，勿使用 yml 内 dev 默认值
- 风控提醒：个人 QQ 号接机器人存在封号风险，建议使用小号

</details>

## 端口速查

| 端口 | 用途 |
|---|---|
| 8080 | 后端 API |
| 5173 | 前端 dev server（/api 代理 8080） |
| 3000 | NapCat HTTP API（机器人消息收发） |
| 6099 | NapCat WebUI（机器人配置） |
| 9880 | GPT-SoVITS 语音合成（TTS） |

## 相关文档

- [`docs/schema.sql`](docs/schema.sql)：建表 DDL（机器人 / 知识库 / 配置中心，共七张表）
- [`RAG-方案.md`](RAG-方案.md)：RAG 知识库设计方案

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
- [NapCatQQ](https://github.com/NapNeko/NapCatQQ)：OneBot 协议端
- [GPT-SoVITS](https://github.com/RVC-Boss/GPT-SoVITS)：少样本语音克隆
- 微软 Edge TTS：免费中文语音合成