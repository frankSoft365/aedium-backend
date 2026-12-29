package com.microsoft.aediumbackend.agent.llm;

public record LlmUsage(Integer promptTokens, Integer completionTokens, Integer totalTokens) {
}
