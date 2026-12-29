package com.microsoft.aediumbackend.agent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.aediumbackend.agent.config.AgentLlmProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZhipuGlmClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private HttpServer server;
    private AgentLlmProperties properties;
    private ZhipuGlmClient client;

    @BeforeEach
    void setUp() throws IOException {
        properties = new AgentLlmProperties();
        properties.setApiKey("test-api-key");
        properties.setModel("glm-4-flash");
        properties.setThinkingEnabled(false);
        properties.setConnectTimeoutMs(2000);
        properties.setRequestTimeoutMs(5000);
        properties.setMaxTokens(512);
        properties.setTemperature(0.3);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/api/paas/v4/");
        client = new ZhipuGlmClient(properties, objectMapper);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void streamChatContentDeltasAndRequestShape() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedPath = new AtomicReference<>();

        server.createContext("/api/paas/v4/chat/completions", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedPath.set(exchange.getRequestURI().getPath());
            String sse = """
                    : keep-alive

                    data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{"role":"assistant","content":"你"}}]}

                    data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{"content":"好"},"finish_reason":null}]}

                    data: {"id":"chatcmpl-1","choices":[{"index":0,"delta":{"content":""},"finish_reason":"stop"}],"usage":{"prompt_tokens":10,"completion_tokens":2,"total_tokens":12}}

                    data: [DONE]

                    """;
            respondSse(exchange, 200, sse);
        });
        server.start();

        List<String> deltas = new ArrayList<>();
        LlmChatRequest request = new LlmChatRequest(
                List.of(LlmMessage.system("你是读者助手"), LlmMessage.user("打个招呼")),
                List.of(new LlmTool("search_articles", "搜索文章", Map.of(
                        "type", "object",
                        "properties", Map.of("keyword", Map.of("type", "string")),
                        "required", List.of("keyword")
                )))
        );

        LlmChatResponse response = client.streamChat(request, deltas::add);

        assertEquals("你好", response.content());
        assertEquals(List.of("你", "好"), deltas);
        assertEquals(List.of(), response.toolCalls());
        assertEquals("stop", response.finishReason());
        assertNotNull(response.usage());
        assertEquals(10, response.usage().promptTokens());
        assertEquals(2, response.usage().completionTokens());
        assertEquals(12, response.usage().totalTokens());

        assertEquals("Bearer test-api-key", capturedAuth.get());
        assertEquals("/api/paas/v4/chat/completions", capturedPath.get());
        JsonNode body = objectMapper.readTree(capturedBody.get());
        assertEquals("glm-4-flash", body.get("model").asText());
        assertTrue(body.get("stream").asBoolean());
        assertEquals(512, body.get("max_tokens").asInt());
        assertEquals(0.3, body.get("temperature").asDouble(), 0.0001);
        assertFalse(body.has("thinking"), "thinking 关闭时不应发送 thinking 字段");
        assertEquals(2, body.get("messages").size());
        assertEquals("system", body.get("messages").get(0).get("role").asText());
        assertEquals("你是读者助手", body.get("messages").get(0).get("content").asText());
        assertEquals("user", body.get("messages").get(1).get("role").asText());
        assertEquals("打个招呼", body.get("messages").get(1).get("content").asText());
        assertEquals(1, body.get("tools").size());
        JsonNode tool = body.get("tools").get(0);
        assertEquals("function", tool.get("type").asText());
        assertEquals("search_articles", tool.get("function").get("name").asText());
        assertEquals("object", tool.get("function").get("parameters").get("type").asText());
    }

    @Test
    void streamChatAssemblesToolCallDeltas() throws Exception {
        server.createContext("/api/paas/v4/chat/completions", exchange -> {
            String sse = """
                    data: {"choices":[{"index":0,"delta":{"role":"assistant","content":""}}]}

                    data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_abc","type":"function","function":{"name":"get_weather","arguments":""}}]}}]}

                    data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\\"city\\":\\""}}]}}]}

                    data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"北京\\"}"}}]}}]}

                    data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}

                    data: [DONE]

                    """;
            respondSse(exchange, 200, sse);
        });
        server.start();

        List<String> deltas = new ArrayList<>();
        LlmChatResponse response = client.streamChat(
                LlmChatRequest.of(List.of(LlmMessage.user("北京天气怎么样"))),
                deltas::add
        );

        assertEquals("", response.content());
        assertTrue(deltas.isEmpty());
        assertEquals("tool_calls", response.finishReason());
        assertEquals(1, response.toolCalls().size());
        LlmToolCall toolCall = response.toolCalls().get(0);
        assertEquals("call_abc", toolCall.id());
        assertEquals("get_weather", toolCall.name());
        assertEquals("{\"city\":\"北京\"}", toolCall.arguments());
    }

    @Test
    void streamChatSerializesAssistantToolCallsAndToolResults() throws Exception {
        AtomicReference<String> capturedBody = new AtomicReference<>();
        server.createContext("/api/paas/v4/chat/completions", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String sse = """
                    data: {"choices":[{"index":0,"delta":{"content":"北京"},"finish_reason":null}]}

                    data: {"choices":[{"index":0,"delta":{"content":"晴"},"finish_reason":"stop"}]}

                    data: [DONE]

                    """;
            respondSse(exchange, 200, sse);
        });
        server.start();

        LlmToolCall toolCall = new LlmToolCall("call_abc", "get_weather", "{\"city\":\"北京\"}");
        LlmChatRequest request = new LlmChatRequest(
                List.of(
                        LlmMessage.user("北京天气怎么样"),
                        LlmMessage.assistant("", List.of(toolCall)),
                        LlmMessage.tool("call_abc", "{\"weather\":\"晴\"}")
                ),
                List.of(new LlmTool("get_weather", "查询天气", Map.of(
                        "type", "object",
                        "properties", Map.of("city", Map.of("type", "string"))
                )))
        );

        LlmChatResponse response = client.streamChat(request, null);

        assertEquals("北京晴", response.content());
        JsonNode messages = objectMapper.readTree(capturedBody.get()).get("messages");
        assertEquals(3, messages.size());
        JsonNode assistant = messages.get(1);
        assertEquals("assistant", assistant.get("role").asText());
        assertEquals("", assistant.get("content").asText());
        assertEquals(1, assistant.get("tool_calls").size());
        JsonNode assistantToolCall = assistant.get("tool_calls").get(0);
        assertEquals("call_abc", assistantToolCall.get("id").asText());
        assertEquals("function", assistantToolCall.get("type").asText());
        assertEquals("get_weather", assistantToolCall.get("function").get("name").asText());
        assertEquals("{\"city\":\"北京\"}", assistantToolCall.get("function").get("arguments").asText());

        JsonNode toolMessage = messages.get(2);
        assertEquals("tool", toolMessage.get("role").asText());
        assertEquals("call_abc", toolMessage.get("tool_call_id").asText());
        assertEquals("{\"weather\":\"晴\"}", toolMessage.get("content").asText());
    }

    @Test
    void streamChatThrowsWithHttpStatusOnNon200() throws Exception {
        server.createContext("/api/paas/v4/chat/completions", exchange -> {
            byte[] bytes = "{\"error\":{\"message\":\"invalid api key\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(401, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();

        AgentLlmException exception = assertThrows(AgentLlmException.class, () ->
                client.streamChat(LlmChatRequest.of(List.of(LlmMessage.user("hi"))), delta -> {
                }));

        assertEquals(401, exception.getHttpStatus());
        assertTrue(exception.getMessage().contains("HTTP 401"));
        assertTrue(exception.getMessage().contains("invalid api key"));
    }

    @Test
    void streamChatFailsFastWithoutApiKey() {
        AtomicInteger requestCount = new AtomicInteger();
        server.createContext("/api/paas/v4/chat/completions", exchange -> {
            requestCount.incrementAndGet();
            respondSse(exchange, 200, "data: [DONE]\n\n");
        });
        server.start();
        properties.setApiKey("");

        AgentLlmException exception = assertThrows(AgentLlmException.class, () ->
                client.streamChat(LlmChatRequest.of(List.of(LlmMessage.user("hi"))), delta -> {
                }));

        assertTrue(exception.getMessage().contains("AGENT_LLM_API_KEY"));
        assertEquals(0, requestCount.get());
    }

    private void respondSse(HttpExchange exchange, int status, String sse) throws IOException {
        byte[] bytes = sse.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
            out.flush();
        }
    }
}
