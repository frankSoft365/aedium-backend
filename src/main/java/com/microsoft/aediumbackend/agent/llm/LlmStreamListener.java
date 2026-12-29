package com.microsoft.aediumbackend.agent.llm;

@FunctionalInterface
public interface LlmStreamListener {
    void onContentDelta(String delta);
}
