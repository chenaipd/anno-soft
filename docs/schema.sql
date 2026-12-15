-- AnnoSoft 建表 DDL（QQ 机器人 / RAG 知识库 / 配置中心，MySQL 库 anno_soft_onebot，由使用方自行执行）
-- bot_ai_preset 建表必须先于其 INSERT；群档案/成员档案/表情库由运行时自动写入。

-- QQ 机器人消息日志（收/发全量）
CREATE TABLE IF NOT EXISTS bot_message_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  session_type VARCHAR(16) NOT NULL COMMENT 'private / group',
  chat_id BIGINT NOT NULL COMMENT '私聊=对方 QQ，群聊=群号',
  sender_id BIGINT NOT NULL COMMENT '发送者 QQ（发出消息=bot 自身）',
  sender_nickname VARCHAR(128) DEFAULT NULL COMMENT '群消息优先群名片',
  direction VARCHAR(8) NOT NULL COMMENT 'in = 收到 / out = 发出',
  status VARCHAR(16) NOT NULL COMMENT 'ok / limited（限流丢弃）/ failed（AI 失败的兜底回复）',
  content TEXT COMMENT '消息文本（非文本段为 CQ 码原样文本）',
  media_urls TEXT COMMENT 'CQ 媒体直链 JSON 数组 [{"type":"image|record|video","url":"..."}]',
  image_desc VARCHAR(255) DEFAULT NULL COMMENT '图像理解一句话描述（vision 转述完成后异步回填；多图取首张，已有值不覆盖）',
  message_id BIGINT DEFAULT 0 COMMENT 'OneBot 消息 id（发出的私聊为 0）',
  message_time DATETIME NOT NULL COMMENT '消息发送时间',
  create_time DATETIME NOT NULL COMMENT '落库时间',
  KEY idx_chat (session_type, chat_id, message_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='QQ 机器人消息日志';

-- AI 人格预设（real-time 查库，改库立即生效）
CREATE TABLE IF NOT EXISTS bot_ai_preset (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  preset_key VARCHAR(64) NOT NULL COMMENT '取用键（yml chat-preset-key / 群档案 preset_key）',
  name VARCHAR(64) NOT NULL COMMENT '预设名（仅人工辨识）',
  system_prompt TEXT NOT NULL COMMENT '系统提示词',
  enabled TINYINT NOT NULL DEFAULT 1 COMMENT '1 启用 / 0 停用',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_preset_key (preset_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='QQ 机器人 AI 人格预设';

-- 群档案（本地知识库：关系/话题/群氛围；人格在 bot_ai_preset，成员在 bot_group_member，本表只管群整体内容）
CREATE TABLE IF NOT EXISTS bot_group_profile (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  group_id BIGINT NOT NULL COMMENT '群号',
  group_name VARCHAR(64) DEFAULT NULL,
  preset_key VARCHAR(64) DEFAULT NULL COMMENT '按群覆盖人格（bot_ai_preset.preset_key），空=用 yml 默认',
  relations TEXT COMMENT '成员之间的关系/背景故事',
  topics TEXT COMMENT '群里常聊的话题',
  notes TEXT COMMENT '其他备注（群规/习惯等）',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_group_id (group_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='QQ 机器人群档案（本地知识库）';

-- 群成员档案（群消息事件自动建档与刷新，persona/notes 人工补充）
CREATE TABLE IF NOT EXISTS bot_group_member (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  group_id BIGINT NOT NULL COMMENT '群号',
  member_qq BIGINT NOT NULL COMMENT '成员 QQ 号',
  display_name VARCHAR(128) NOT NULL COMMENT '显示名（群名片优先，事件自动刷新）',
  role VARCHAR(32) DEFAULT NULL COMMENT '群身份：群主/管理员（事件自动刷新，普通成员为空）',
  persona TEXT COMMENT '性格、说话风格、关注点（人工补充，AI 认识此人的核心字段）',
  notes TEXT COMMENT '其他备注：忌讳、背景、特殊约定（人工补充）',
  last_seen DATETIME DEFAULT NULL COMMENT '最近一次发言时间（事件自动刷新）',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_group_member (group_id, member_qq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='QQ 机器人群成员档案（事件自动建档）';

-- 表情库（消息事件自动收集全量图片，前端管理页策展；直链 rkey 有有效期，靠收集/发送成功回写保鲜）
CREATE TABLE IF NOT EXISTS bot_sticker (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  file_key VARCHAR(128) NOT NULL COMMENT '去重键（CQ 码 file 参数的 hash 文件名）',
  summary VARCHAR(128) DEFAULT NULL COMMENT '图片描述（CQ summary 原值，普通图片可能为空）',
  url TEXT NOT NULL COMMENT '最近一次出现的下载直链（rkey 有有效期）',
  source_chat VARCHAR(32) DEFAULT NULL COMMENT '最近来源（group:群号 / private:QQ）',
  hit_count INT NOT NULL DEFAULT 1 COMMENT '累计出现次数（加权随机选取）',
  last_seen DATETIME NOT NULL COMMENT '最近出现时间（新鲜度窗口判断）',
  create_time DATETIME NOT NULL COMMENT '收录时间',
  UNIQUE KEY uk_file_key (file_key),
  KEY idx_last_seen (last_seen)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='bot 表情库（消息事件自动收集）';

-- 知识库文档登记（RAG 模块 anno-rag-starter；只管元信息，向量本体在 data/rag/vector-store.json，
-- doc_id 与向量 chunk metadata 的 docId 关联，删除文档时按它过滤删向量）
CREATE TABLE IF NOT EXISTS knowledge_doc (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  doc_id VARCHAR(32) NOT NULL COMMENT '文档 id（入库生成的 UUID，向量 chunk metadata 按它关联）',
  file_name VARCHAR(255) NOT NULL COMMENT '上传时的原始文件名',
  chunk_count INT NOT NULL COMMENT '切块后的 chunk 数',
  file_size BIGINT NOT NULL COMMENT '文件字节数',
  create_time DATETIME NOT NULL COMMENT '入库时间',
  UNIQUE KEY uk_doc_id (doc_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='RAG 知识库文档登记';

-- 系统配置（配置中心：DB 覆盖 yml 默认值的二级配置源，一域一行；
-- 不建表时应用正常启动、回落 yml 默认值，但管理页在线保存不可用）
CREATE TABLE IF NOT EXISTS sys_config (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  config_key VARCHAR(64) NOT NULL COMMENT '配置域键（如 bot.group）',
  config_value TEXT NOT NULL COMMENT '覆盖项 JSON（完整属性键 → 字符串值，列表逗号分隔）',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_config_key (config_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统配置（DB 覆盖 yml 默认值）';
