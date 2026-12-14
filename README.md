# AnnoSoft

前后端分离的 Web 应用（Spring Boot 4 / JDK 21 + Vue 3），内置 Web 管理端、AI 对话服务与 QQ 机器人三大能力，功能模块全部按开关启停。

## 功能

### Web 管理端
- 登录认证（JWT token，默认账号 `admin / admin123`）
- Dashboard 聚合面板
- AI 聊天页：SSE 流式输出、markdown 渲染、多会话记录
- 在线会话管理（在线列表 / 强制下线 / 滑动续期，需 Redis）

### AI 服务
- Spring AI 接入 DeepSeek（OpenAI 兼容协议，可切换火山方舟 / 通义 / Ollama 等）
- 流式接口 `POST /api/ai/chat/stream`（SSE）

### QQ 机器人
- 通过 NapCatQQ（OneBot 11 协议）用个人 QQ 号本地登录接入
- **私聊**：AI 自动回复，上下文 16 条 / 30 分钟，限流 10 次/分钟
- **群聊**：像真人一样参与对话——只有被 @ / 被回复 / 命中唤醒词才触发 AI 决策，模型自行判断是否值得回应（不值得就沉默）；发言有冷却、分钟限流、每日配额三重自保
- **语音回复**：AI 回复可整条转语音发出（语音替代文字，失败自动降级文字）。双 TTS 提供方：Edge（微软免费，中文）/ GPT-SoVITS（本机部署，克隆音色+情绪），按回复语言自动路由；AI 还会按回复心情自选情绪（开心/害羞/调侃…），合成前切换对应情绪的音色
- **人格与知识全在数据库**：人格预设（`bot_ai_preset`）、群档案（`bot_group_profile`）、成员档案（`bot_group_member`）改库即时生效，无需重启
- 消息收发全量落库（`bot_message_log`，自动提取图片/语音/视频直链）
- 调试模式：指定群回复只打日志不真发，方便先观察再上线

## 环境要求

- JDK 21、Maven 3.9+
- Node.js 22+（前端）
- MySQL 8+、Redis
- QQ 桌面客户端 + NapCatQQ（仅 QQ 机器人功能需要）
- GPT-SoVITS 本地服务 + ffmpeg（仅语音回复功能需要，见下方「日常启停」）

## 快速开始

### 1. 启动后端（端口 8080）

```bash
mvn package -DskipTests
java -jar backend/anno-server/target/anno-server-*.jar
```

或 IDEA 直接运行 `AnnoServerApplication`。

数据库与 Redis 默认连本地（`localhost:3306/anno_soft_onebot`、`localhost:6379`），见 `backend/anno-server/src/main/resources/application.yml`。

### 2. 初始化数据库

```sql
CREATE DATABASE anno_soft_onebot DEFAULT CHARSET utf8mb4;
```

QQ 机器人与 RAG 知识库共六张表的 DDL 见 [`docs/schema.sql`](docs/schema.sql)，自行执行；人格预设（`bot_ai_preset`）按需 INSERT。

### 3. 启动前端（端口 5173）

```bash
cd frontend
npm install
npm run dev
```

访问 http://localhost:5173，`/api` 自动代理到 8080，账号 `admin / admin123`（演示账号，接用户体系后替换）。

> 角色立绘/卡面/KV 等版权素材不随仓库分发：相关页面通过 `import.meta.glob` 加载本地素材，缺图自动降级为占位/渐变背景；自行持有素材时放入 `frontend/src/assets/` 对应目录即自动上屏。

### 4. 配置 AI Key

环境变量注入（不写进配置文件与代码）：

| 变量 | 说明 | 默认 |
|---|---|---|
| `AI_API_KEY` | DeepSeek 平台 key（platform.deepseek.com），**AI 功能必填** | 无 |
| `AI_BASE_URL` | OpenAI 兼容端点 | `https://api.deepseek.com` |
| `AI_MODEL` | 模型名 | `deepseek-chat` |
| `EMBEDDING_API_KEY` | RAG 向量化 key（硅基流动 bge-m3），知识库功能必填 | 无 |
| `MYSQL_PASSWORD` | 本地 MySQL 密码，机器人落库必填 | 无 |
| `ONEBOT_REPORT_TOKEN` / `ONEBOT_API_TOKEN` | NapCat WebUI 两处 token（上报验签 / 发消息），机器人必填 | 无 |
| `ANNO_BOT_QQ` | 机器人 QQ 号（自动拉起免扫码登录） | `0`（不拉起） |
| `ANNO_VOICE_ALL_GROUPS` | 语音全开群号列表（逗号分隔） | 空 |
| `ANNO_SOVITS_PACK_ROOT` / `ANNO_SOVITS_PYTHON` / `ANNO_SOVITS_BASE_DIR` | GPT-SoVITS 分享包根目录 / Python 解释器 / 仓库根（日语语音需要） | 空 / `python3` / 空 |
| `ANNO_JWT_SECRET` | JWT 签名密钥（>=32 字节），生产必改 | 开发占位值 |
| `IMAGEGEN_API_KEY` | 百炼生图 key（provider=qwen 时） | 无 |

> IDEA 启动的进程不读取 `~/.zshrc`，需在 Run Configuration → Environment variables 里配置上述变量。未配置时应用可正常启动，对应功能降级或报 401。

### 5. 接入 QQ 机器人（可选）

1. 安装 NapCatQQ（官方 GitHub Releases 一键包），用它登录机器人 QQ 小号
2. NapCat WebUI（http://localhost:6099）网络配置两处，**token 相互独立、各自自动生成**：
   - **HTTP 服务器**：监听端口 3000 → 其 token 填入 yml 的 `anno.onebot.api-token`
   - **HTTP 客户端**：上报地址 `POST http://127.0.0.1:8080/onebot/event` → 其 token 填入 `anno.onebot.report-token`
3. yml 打开 `anno.onebot.enabled: true` 并重启后端
4. 群聊回复开关：`anno.onebot.group.enabled`（默认 true）

### 6. QQ 机器人日常启停（运行手册）

**启动顺序：后端 → GPT-SoVITS（要用语音时）→ NapCat（最后）**。
NapCat 一起来就向上报地址推消息，后端没起会丢上报（不补投）；GPT-SoVITS 没就绪只会让语音临时降级文字，不影响启动顺序。

#### 后端（端口 8080）

```bash
mvn package -DskipTests
java -jar backend/anno-server/target/anno-server-*.jar
```

（`AI_API_KEY` 环境变量见上文第 4 步；终端启动会读取 `~/.zshrc`，IDEA 启动需在 Run Configuration 里配。）

#### GPT-SoVITS 语音服务（端口 9880，语音功能需要）

启动（**必须先 cd 到仓库根目录**，api_v2 内部用相对路径加载配置与模型）：

```bash
cd <你的 GPT-SoVITS 仓库根目录> && \
<你的 Python 解释器路径> api_v2.py \
  -a 127.0.0.1 -p 9880 -c GPT_SoVITS/configs/tts_infer.yaml
```

- 启动到就绪约 **20~40 秒**（加载 MPS 模型）；日志出现 `Uvicorn running on http://127.0.0.1:9880` 即就绪
- 就绪探测：`curl -s -o /dev/null -w "%{http_code}" http://127.0.0.1:9880/docs` 输出 `200`
- 加载权重时日志出现大段 `_IncompatibleKeys(missing_keys=['enc_q...'])` 是正常现象，不是错误
- 首个合成请求含预热约 14 秒，之后热状态约 5 秒一条
- 停止：

```bash
pkill -f api_v2.py
```

- 没启动也不影响机器人文字回复：GPT-SoVITS 不在线时语音自动降级文字，服务恢复后下一条回复自动变回语音

#### NapCat / QQ（最后启动）

**必须带 `NAPCAT_DISABLE_MULTI_PROCESS=1` 环境变量**——否则 NapCat 会跑在 QQ 的子进程里，macOS 的库校验拒绝加载它的原生插件（FFmpeg/协议组件全部加载失败），语音发送会静默降级成文字：

```bash
NAPCAT_DISABLE_MULTI_PROCESS=1 '/Applications/QQ.app/Contents/MacOS/QQ' --no-sandbox -q <机器人QQ号>
```

- `-q <机器人QQ号>`：快速登录机器人 QQ 号（免扫码）
- 启动后验证：终端日志出现 `[FFmpeg] ✓ 使用 Native Addon 适配器`；若看到 `FFmpeg Native Addon 加载失败` = 忘了带环境变量，退出重开
- 停止：在运行它的终端按 `Ctrl+C`（或另开终端执行 `pkill -f "QQ.app/Contents/MacOS/QQ"`）
- 注意：**不要同时启动第二个 QQ 实例**（包括临时测试），同一账号会被顶下线（KickedOffLine）

#### 语音角色切换

改 yml `anno.voice.character`（六角色：朋花 / 萤 / 凪 / 茉幌 / 枣 / 奏多，详见 `application.yml` 注释）后重启后端——新角色的参考音频、情绪列表、模型权重都会自动加载，无需动 GPT-SoVITS 侧。

## 使用要点

- **功能开关**集中在 yml 的 `anno.*` 前缀下（web / auth / redis / mybatis / onebot / onebot.group），默认值与含义见 `application.yml` 内注释；阈值类参数改动需重启，人格/知识类改数据库即时生效
- **调人格**：改 `bot_ai_preset.system_prompt` 即改即生效；**教它认识群里的人**：`bot_group_member` 由群消息自动建档（名片/身份/活跃自动刷新），人工只需 `UPDATE` 补 `persona`（性格）与 `notes`（备注）；群整体的关系/话题维护在 `bot_group_profile`
- **群聊调试**：`anno.onebot.group.dry-run-groups` 填入群号，该群回复只打日志不真发（落库 `status=dry_run`，限流/冷却不计数，可连续触发观察）
- **消息追溯**：`bot_message_log` 收发全量记录，`media_urls` 含图片/语音/视频直链，`status` 区分 ok / limited / failed / dry_run
- **唤醒词**：群聊默认唤醒词 `anno`（`anno.onebot.group.wake-words` 可改），群成员消息里包含即触发
- **日志**：`com.annosoft` 包 DEBUG 已开，机器人链路日志较全，排障先看控制台
- **安全**：MySQL 密码、JWT secret、NapCat token 等生产环境必须替换为环境变量注入，勿使用 yml 内 dev 默认值
- **风控提醒**：个人 QQ 号接机器人存在封号风险，建议使用小号

## 端口速查

| 端口 | 用途 |
|---|---|
| 8080 | 后端 API |
| 5173 | 前端 dev server（/api 代理 8080） |
| 3000 | NapCat HTTP API（机器人消息收发） |
| 6099 | NapCat WebUI（机器人配置） |
| 9880 | GPT-SoVITS 语音合成（TTS） |
