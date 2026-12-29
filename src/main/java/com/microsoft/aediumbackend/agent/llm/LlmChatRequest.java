package com.microsoft.aediumbackend.agent.llm;

import java.util.List;

public record LlmChatRequest(List<LlmMessage> messages, List<LlmTool> tools) {

    public static LlmChatRequest of(List<LlmMessage> messages) {
        return new LlmChatRequest(messages, List.of());
    }
}
