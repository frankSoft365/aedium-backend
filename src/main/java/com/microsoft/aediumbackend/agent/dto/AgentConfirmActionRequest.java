package com.microsoft.aediumbackend.agent.dto;

import lombok.Data;

@Data
public class AgentConfirmActionRequest {
    /**
     * 仅 create_comment 支持；其它写工具传该字段会被拒绝。
     */
    private String editContent;
}
