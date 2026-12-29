package com.microsoft.aediumbackend.agent.llm;

public interface LlmClient {

    /**
     * 发起流式对话；文本增量通过 listener 回调，工具调用在流结束后聚合返回
     */
    LlmChatResponse streamChat(LlmChatRequest request, LlmStreamListener listener);
}
