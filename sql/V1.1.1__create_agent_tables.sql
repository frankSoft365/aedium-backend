-- ============================================
-- 数据库迁移脚本
-- 版本: V1.1.1
-- 创建时间: 2026-12-29
-- 描述: 新增 Agent 会话、消息、待确认动作表
-- ============================================

USE aedium;
BEGIN;

CREATE TABLE `agent_conversation`
(
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '归属用户ID',
    `title`       VARCHAR(100)    NOT NULL COMMENT '会话标题',
    `is_delete`   TINYINT         NOT NULL DEFAULT 0 COMMENT '逻辑删除：0-未删除，1-已删除',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_update` (`user_id`, `is_delete`, `update_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='Agent 会话表';

CREATE TABLE `agent_message`
(
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `conversation_id` BIGINT UNSIGNED NOT NULL COMMENT '所属会话ID',
    `role`            VARCHAR(16)     NOT NULL COMMENT '角色：USER / ASSISTANT',
    `content`         TEXT            NOT NULL COMMENT '消息文本',
    `extra`           JSON            NULL     DEFAULT NULL COMMENT '结构化附加信息：citations、actionIds、finishReason 等',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_conversation_id` (`conversation_id`, `id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='Agent 消息表';

CREATE TABLE `agent_pending_action`
(
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `conversation_id` BIGINT UNSIGNED NOT NULL COMMENT '所属会话ID',
    `message_id`      BIGINT UNSIGNED NOT NULL COMMENT '提案所在的助手消息ID',
    `user_id`         BIGINT UNSIGNED NOT NULL COMMENT '归属用户ID',
    `tool_name`       VARCHAR(64)     NOT NULL COMMENT '写工具名',
    `params`          JSON            NOT NULL COMMENT '提案参数快照（不可被客户端修改）',
    `preview_summary` VARCHAR(500)    NOT NULL COMMENT '展示给用户的人类可读摘要',
    `status`          VARCHAR(16)     NOT NULL COMMENT '状态：PENDING / EXECUTING / EXECUTED / FAILED / CANCELLED / EXPIRED',
    `executed_params` JSON            NULL     DEFAULT NULL COMMENT '实际执行参数（create_comment 的编辑后内容记录在此）',
    `result`          JSON            NULL     DEFAULT NULL COMMENT '执行结果摘要',
    `error_message`   VARCHAR(500)    NULL     DEFAULT NULL COMMENT '失败原因',
    `expire_time`     DATETIME        NOT NULL COMMENT '过期时间（创建 + 10 分钟）',
    `executed_at`     DATETIME        NULL     DEFAULT NULL COMMENT '执行时间',
    `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_status` (`user_id`, `status`),
    KEY `idx_conversation` (`conversation_id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci COMMENT ='Agent 待确认写操作表';

COMMIT;

-- ============================================
-- 迁移完成
-- ============================================
