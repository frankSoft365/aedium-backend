package com.microsoft.aediumbackend.agent.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AgentActionVO {
    private Long id;
    private Long conversationId;
    private Long messageId;
    private String toolName;
    private Map<String, Object> params;
    private String previewSummary;
    private String status;
    private Boolean editable;
    private Map<String, Object> executedParams;
    private Map<String, Object> result;
    private String errorMessage;
    private LocalDateTime expireAt;
    private LocalDateTime executedAt;
}
