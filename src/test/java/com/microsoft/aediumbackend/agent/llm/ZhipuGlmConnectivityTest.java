package com.microsoft.aediumbackend.agent.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.aediumbackend.agent.config.AgentLlmProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实智谱 GLM 连通性冒烟测试；仅在设置 AGENT_LLM_API_KEY 时运行
 */
@EnabledIfEnvironmentVariable(named = "AGENT_LLM_API_KEY", matches = ".+")
class ZhipuGlmConnectivityTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ZhipuGlmClient newClient() {
        AgentLlmProperties properties = new AgentLlmProperties();
        String baseUrl = System.getenv("AGENT_LLM_BASE_URL");
        if (baseUrl != null && !baseUrl.isBlank()) {
            properties.setBaseUrl(baseUrl);
        }
        properties.setApiKey(System.getenv("AGENT_LLM_API_KEY"));
        String model = System.getenv("AGENT_LLM_MODEL");
        if (model != null && !model.isBlank()) {
            properties.setModel(model);
        }
        properties.setThinkingEnabled(Boolean.parseBoolean(System.getenv("AGENT_LLM_THINKING_ENABLED")));
        properties.setMaxTokens(512);
        properties.setRequestTimeoutMs(60000);
        return new ZhipuGlmClient(properties, objectMapper);
    }

    @Test
    void streamingChatReturnsText() {
        List<String> deltas = new ArrayList<>();
        LlmChatResponse response = newClient().streamChat(
                LlmChatRequest.of(List.of(
                        LlmMessage.system("你是一个简洁的中文助手。"),
                        LlmMessage.user("请只回复两个字：你好")
                )),
                deltas::add
        );

        assertFalse(response.content().isBlank(), "模型应返回非空文本");
        assertEquals(response.content(), String.join("", deltas), "流式增量拼接应与最终内容一致");
        assertNotNull(response.finishReason(), "应返回 finish_reason");
    }

    @Test
    void toolCallingRoundTrip() {
        ZhipuGlmClient client = newClient();
        LlmTool weatherTool = new LlmTool(
                "get_weather",
                "查询指定城市的天气",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "city", Map.of("type", "string", "description", "城市名，例如 北京")
                        ),
                        "required", List.of("city")
                )
        );
        LlmChatResponse first = client.streamChat(
                new LlmChatRequest(
                        List.of(
                                LlmMessage.system("你必须调用提供的工具获取信息，不要编造。"),
                                LlmMessage.user("请调用 get_weather 工具查询北京的天气。")
                        ),
                        List.of(weatherTool)
                ),
                delta -> {
                }
        );

        assertTrue(first.toolCalls() != null && !first.toolCalls().isEmpty(), "模型应发起工具调用");
        LlmToolCall toolCall = first.toolCalls().stream()
                .filter(call -> "get_weather".equals(call.name()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未返回 get_weather 工具调用: " + first.toolCalls()));
        assertNotNull(toolCall.id());
        assertFalse(toolCall.id().isBlank(), "工具调用应有 id");
        assertFalse(toolCall.arguments().isBlank(), "工具调用应有 arguments");
        assertTrue(toolCall.arguments().contains("北京"), "arguments 应包含城市参数: " + toolCall.arguments());

        List<LlmMessage> secondMessages = new ArrayList<>();
        secondMessages.add(LlmMessage.system("你必须基于工具结果回答，不要编造。"));
        secondMessages.add(LlmMessage.user("请调用 get_weather 工具查询北京的天气。"));
        secondMessages.add(LlmMessage.assistant(first.content() == null ? "" : first.content(), List.of(toolCall)));
        secondMessages.add(LlmMessage.tool(toolCall.id(), "{\"city\":\"北京\",\"weather\":\"晴\",\"temperature\":\"25℃\"}"));

        LlmChatResponse second = client.streamChat(
                new LlmChatRequest(secondMessages, List.of(weatherTool)),
                delta -> {
                }
        );

        assertFalse(second.content().isBlank(), "完成工具调用后模型应返回最终回答");
    }
}
