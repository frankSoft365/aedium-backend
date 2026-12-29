package com.microsoft.aediumbackend.agent.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.microsoft.aediumbackend.handler.JacksonTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@TableName(value = "agent_pending_action", autoResultMap = true)
public class AgentPendingAction {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_EXECUTING = "EXECUTING";
    public static final String STATUS_EXECUTED = "EXECUTED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String STATUS_EXPIRED = "EXPIRED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    private Long messageId;
    private Long userId;
    private String toolName;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> params;

    private String previewSummary;
    private String status;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> executedParams;

    @TableField(typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> result;

    private String errorMessage;
    private LocalDateTime expireTime;
    private LocalDateTime executedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
