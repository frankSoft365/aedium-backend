package com.microsoft.aediumbackend.agent.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AgentCreateConversationRequest {
    @Size(max = 100, message = "会话标题最多100字")
    private String title;
}
