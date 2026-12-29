package com.microsoft.aediumbackend.agent.llm;

import java.util.List;

public record LlmChatResponse(String content, List<LlmToolCall> toolCalls, String finishReason, LlmUsage usage) {
}
