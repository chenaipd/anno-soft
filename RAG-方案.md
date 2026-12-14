# RAG + 向量知识库方案

2026-11-20 定稿并落地 P1。这篇把方案的来龙去脉记全：为什么这么选、东西是怎么工作的、代码落在哪、后面还打算做什么。MCP 的部分一并记了，虽然它排在 P2 还没动工。

做这个的目的有两个：一是把 RAG 这套东西在自己的项目里真正用起来，不是跑个 demo；二是之后找工作（后端 | AI 方向）面试要有东西可聊，所以选型标准不是最省事，而是每个决策都能讲出为什么，并且留得下深挖的空间。

## 先把几个概念说清楚

Embedding 模型是一个把文本变成一串数字（向量）的模型，和聊天模型是两种东西。聊天模型输入文字输出文字，embedding 模型输入文字输出一个固定长度的浮点数组，比如 bge-m3 输出 1024 个数。它不会说话，只做"语义坐标化"。关键性质是语义相近的文本向量距离就近："今天热死了"和"气温也太高了"没有一个共同关键词，LIKE 和分词都搜不到彼此，但向量距离很近。这就是 RAG 的根基——用户问"群主上次说的那个装机配置是啥"，即使知识库原文写的是"CPU 用 7800X3D"，靠语义距离也能召回。

向量算出来得有地方存，并且支持"找最近的 K 个"这种查询，这个地方就是 VectorStore，相当于知识库的数据库。问题在于 ORDER BY 向量距离 LIMIT 5 这种查询，普通 MySQL 8 和我机器上的普通 Redis 都不会做（没有向量索引），支持的都是专门产品：Redis Stack、PGVector、Qdrant、Milvus，而我一个都没部署。所以"受基础设施约束"的意思就是选型被环境筛选：要么新养一个常驻服务（个人项目不值），要么用 Spring AI 自带的 SimpleVectorStore——向量全放内存，查询暴力遍历算距离，落盘成一个 JSON 文件。没有索引，但 1 万条 chunk 暴力算一遍也就毫秒级（bge-m3 1024 维 × 4 字节 ≈ 4KB/条，1 万条约 40MB 内存），我的规模根本用不着专业向量库。代码只依赖 Spring AI 的 VectorStore 接口，以后想换 Qdrant 只动自动配置类，业务零改动。

入库管道就是把文档变成可检索向量的加工流水线，类比 ETL：原始文件（pdf/docx/md/txt）→ Tika 抽成纯文本 → TokenTextSplitter 按约 800 token 切块 → 每块调 embedding 模型向量化 → 向量 + 原文 + 元数据一起写进 VectorStore。切块是核心：一整本书压成一个向量语义被平均成一锅粥，什么都搜不准，而且检索回来要塞进 prompt，整本书塞不下；切成小段才能"问什么就召回什么那几段"。

查询时的完整链路：用户提问 → 同一个 embedding 模型向量化 → VectorStore 找 top-5 相近 chunk → 把这几段原文拼进 prompt（"参考资料：…"）→ DeepSeek 据此回答。这就是 RAG：检索（R）增强（A）生成（G）。聊天模型本身没变，只是喂给它的 prompt 多了检索来的资料。

## 选型和理由

Embedding 定硅基流动的 BAAI/bge-m3，免费，中文效果好。硬约束是 DeepSeek 平台只有 chat 接口没有 embedding 接口，必须另找模型源。备选是本地 Ollama（bge-m3/nomic-embed-text），隐私最好零费用，留作 P3 的可切换第二步——"私有化部署 embedding"是企业真实需求，也是好谈资。接法上零新依赖：现有 spring-ai-starter-model-openai 支持 spring.ai.openai.embedding.base-url/api-key/options.model 单独覆盖 embedding 端点，chat 仍走 DeepSeek 互不干扰。

VectorStore 起步 SimpleVectorStore，理由上面说了。P3 计划 docker 起一个 Qdrant（或 PGVector）配置切换过去实测对比——这一步成本半天，换来一整段面试素材：暴力检索 vs HNSW 索引的原理、召回率/延迟的实测数字、什么规模该换专业向量库。"两种都跑过、有对比数据"比"我用过 Milvus"值钱。

文档解析用 Tika（spring-ai-tika-document-reader），pdf/docx/md/txt 通吃。切块用 TokenTextSplitter，chunk-size 默认 800 token 可调。注意 Spring AI 2.0.1 删了旧的 5 参构造器，要用 builder().withChunkSize()（落地时实测踩到）。

检索接入是双模式，这是整个方案里我最想保留的设计：

- Web 问答页（AiChatController）挂 QuestionAnswerAdvisor，每次提问自动检索 top-k 拼进 prompt。问答场景召回优先，简单直接。
- QQ 群聊（BotGroupChatService.decide()）做成 @Tool 知识检索工具（agentic RAG），和现有 webSearchTool 并列挂载，模型自己决定查不查。理由是群聊大部分消息是闲聊，无脑注入检索结果会污染人格提示词、诱导它不该说话时说话；工具模式与现有"模型自主决策 + NO_REPLY 沉默"的设计哲学一致。

大多数人的 RAG 是无脑检索拼 prompt，"同一套知识库两种接法、各自什么场景"是架构判断题，比背八股有说服力。

## MCP：只做 client

MCP 有两个方向。server 是把自己的能力暴露出去给别人消费——没有人会来消费我这个项目，白做，砍掉。client 是让机器人消费外部现成工具，不用自己写，这个做。

技术上就一个依赖 spring-ai-starter-mcp-client，yml 的 spring.ai.mcp.client.* 声明 server 列表（stdio 配启动命令，远程配 URL），注入 SyncMcpToolCallbackProvider 转成 ToolCallback，在 decide() 里 .toolCallbacks(...) 与现有 .tools() 并列，Web 聊天同样可挂。照惯例包一层 anno.mcp.enabled 开关。

首批只接 1~2 个，fetch 类最实用（读群友发的链接内容，现在它只能看文字）；高德地图（需 key）、12306/股票/汇率类社区 server 看需求。风险三条：stdio server 等于在本机跑第三方进程，只选官方/高星的；工具描述全部进上下文，接多了 token 膨胀 + DeepSeek 误调用率上升；每轮工具调用加几秒延迟，要给工具轮数上限。

知识检索工具继续用进程内 @Tool，不绕 MCP 协议——MCP 是给跨进程/跨机器的工具用的，进程内调用绕协议纯属浪费。这个边界判断本身就是面试标准答案。

## 代码结构（P1 已落地）

沿用项目"功能拆 anno-*-starter + anno.* 开关"的惯例，关掉即回到现状。

新模块 backend/anno-rag-starter：

- config/AnnoRagProperties：anno.rag.*（enabled 默认关 / store-path 默认 data/rag/vector-store.json / top-k 5 / similarity-threshold 0.5 / chunk-size 800）。阈值是余弦相似度，bge-m3 下无关文本常见 0.3~0.4、相关 0.55+，0.5 偏保守，召回不足可调低。
- config/RagAutoConfiguration：SimpleVectorStore 手动装配（无官方 starter），启动时从 JSON 文件加载；afterName 排在 OpenAiEmbeddingAutoConfiguration 之后，EmbeddingModel 不存在时条件不成立、应用照常启动。另装配 QuestionAnswerAdvisor，检索参数与 @Tool 链路共用同一套配置。
- KnowledgeIngestService：入库管道 + 按 docId 过滤删除。每个 chunk 的 metadata 带 docId（删整篇用）和 source（来源文件名）。入库/删除 synchronized——内存 Map 与 JSON 落盘不是原子操作，并发写会丢更新，个人项目流量串行足够。
- KnowledgeSearchService：top-k + 阈值检索，格式化成"参考资料"文本，两条链路共用保证格式一致。

anno-server 侧（2026-11-20 功能域分包后，知识库业务收在 knowledge/，模块内按角色分 controller/vo/service/persistence 子包；bot 侧适配器在 bot/tool/）：

- knowledge/persistence/KnowledgeDocEntity + KnowledgeDocMapper：knowledge_doc 登记表，只管元信息，向量本体在 JSON 文件，doc_id 是两边关联的键。
- knowledge/service/KnowledgeManageService：上传入库 / 列表 / 删除。一致性口径是先写向量再登记元数据——登记失败留无主 chunk（检索可见但列表不可管）可接受；反向失败会留"列表有、检索无"的假文档，更误导。
- bot/tool/BotKnowledgeTool：@Tool 知识检索，description 写清边界（涉及知识库内容才调，闲聊/实时信息不调，无结果如实说不知道）。写法照 BotWebSearchTool，不抛异常——异常会被 decide 兜底成整轮回复失败，太重。放 bot/tool 而非 knowledge 是看类的作用：它是 bot 侧的 AI 工具适配器（与 WebSearchTool 对称），不是知识库管理业务。
- knowledge/controller/KnowledgeController + knowledge/vo/KnowledgeDocVO：/api/knowledge/docs 上传（multipart）/ 列表 / 删除，rag 关闭时 Controller 不装配、接口 404。
- 两处最小侵入：BotGroupChatService 构造器 ObjectProvider 注入 knowledgeTool、decide() 里与 webSearchTool 并列 .tools()；AiChatController 注入 ObjectProvider<QuestionAnswerAdvisor>，开启时 .advisors()，关闭时行为与从前完全一致。

配置（application.yml）：anno.rag.enabled: true（dev 开着）；spring.ai.openai.embedding.base-url 默认 https://api.siliconflow.cn，api-key 走环境变量 EMBEDDING_API_KEY，model 默认 BAAI/bge-m3。key 不写进配置和代码，IDEA 启动配 Run Configuration（和 AI_API_KEY 一样）。

依赖共 3 个新件，版本全由 spring-ai-bom（2.0.1）管：spring-ai-vector-store、spring-ai-vector-store-advisor、spring-ai-tika-document-reader。双 Maven 仓库都已补齐（~/.m2 原本完全没有 spring-ai，这次全量下载了一遍），mvn compile 两边均通过。

## DDL

MySQL 库 anno_soft_onebot，自行执行（也已补进 CLAUDE.md 的 DDL 章节）：

```sql
CREATE TABLE IF NOT EXISTS knowledge_doc (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  doc_id VARCHAR(32) NOT NULL COMMENT '文档 id（入库生成的 UUID，向量 chunk metadata 按它关联）',
  file_name VARCHAR(255) NOT NULL COMMENT '上传时的原始文件名',
  chunk_count INT NOT NULL COMMENT '切块后的 chunk 数',
  file_size BIGINT NOT NULL COMMENT '文件字节数',
  create_time DATETIME NOT NULL COMMENT '入库时间',
  UNIQUE KEY uk_doc_id (doc_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 知识库文档登记';
```

## 验证路径

运行时端到端还没跑（截至 2026-11-20 缺 EMBEDDING_API_KEY 和表），配好后按这个顺序验：

1. 启动后端，上传一份 md/pdf：POST /api/knowledge/docs（multipart file），确认 data/rag/vector-store.json 生成、knowledge_doc 有记录。
2. Web 聊天问文档内的问题，SSE 回答应引用文档内容。
3. dry-run-groups 测试群触发知识类提问，日志确认 [knowledgeSearch] 被调用；闲聊确认不调用、NO_REPLY 正常。
4. anno.rag.enabled: false 重启，回归现状（接口 404、AI 链路无工具无 Advisor）。
5. 删除文档后再问同一问题，确认不再召回。

前端知识库管理页（上传/列表/删除）有意后置，先 curl 验证后端，页面不阻塞 P1。

## 风险和注意点

- embedding 维度锁定：选定模型入库后换 embedding 模型必须删库文件全量重建（语义空间不一致），选型一次想好。
- 机器人延迟：decide() 是阻塞调用，每多一轮工具调用多几秒；知识工具 + 联网搜索 + 以后的 MCP 同时挂时延迟明显上升，语音链路更甚，要给工具轮数上限。
- DeepSeek function calling 偶发不稳：多工具并存注意误调用率，工具 description 写清边界（websearch 已验证这套做法有效）。
- SimpleVectorStore 的 JSON 文件要放固定数据目录（data/rag/），删文档必须向量 + 元数据一起删。
- 新增依赖记得双仓库都有构件，否则 IDEA 和命令行一边报错。

## 后续规划

P2（约 1 天）：MCP client，接 1~2 个远程 server（fetch 类），挂进 decide() 和 Web 聊天，配工具轮数上限，anno.mcp.enabled 开关。

P3（深度项，按需挑 2~3 个做深，比铺满更有聊头）：

- Qdrant/PGVector 切换对比：暴力 vs HNSW，实测召回率/延迟数字。
- rerank：bge-reranker 对 top-k 精排，"检索不准怎么办"的标准答案。
- 混合检索：关键词 + 向量，各自补对方的盲区。
- 检索评估集：自建几十条问答对测召回命中率，有数字就赢过大多数人。
- Ollama 本地 embedding 可切换：私有化部署谈资。

面试追问与实现的对应关系：chunk 怎么切（TokenTextSplitter 参数与粒度权衡）、检索不准怎么办（阈值/rerank/混合）、效果怎么评估（评估集）、function calling 循环怎么控（轮数上限/超时/降级，机器人已有限流冷却体系）、MCP 和直接写工具的区别（进程内 @Tool vs 跨进程 MCP 的边界）、向量库选型（Simple vs Qdrant 实测）。这些不用全做，P1 跑通后挑着做深。

简历那句话到时候可以写：在 Spring Boot 4 + Spring AI 2 项目中落地 RAG 知识库（双模式检索接入）与 MCP 工具生态，完成向量库选型对比与检索效果评估。每个词背后都要有亲手做的东西撑着。