package com.microsoft.aediumbackend.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AgentChatRequest {
    @Positive(message = "会话ID不合法")
    private Long conversationId;

    @NotBlank(message = "消息内容不能为空")
    @Size(min = 1, max = 2000, message = "消息长度需在1到2000字之间")
    private String message;
}
