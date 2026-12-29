package com.microsoft.aediumbackend.agent.llm;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.microsoft.aediumbackend.agent.config.AgentLlmProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
public class ZhipuGlmClient implements LlmClient {

    private static final String DEFAULT_BASE_URL = "https://open.bigmodel.cn/api/paas/v4";

    private final AgentLlmProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public ZhipuGlmClient(AgentLlmProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
    }

    @Override
    public LlmChatResponse streamChat(LlmChatRequest request, LlmStreamListener listener) {
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            throw new AgentLlmException("LLM 请求消息不能为空");
        }
        if (!StringUtils.hasText(properties.getApiKey())) {
            throw new AgentLlmException("未配置智谱 API Key（AGENT_LLM_API_KEY）");
        }
        LlmStreamListener safeListener = listener == null ? delta -> {
        } : listener;

        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(chatCompletionsUrl()))
                .timeout(Duration.ofMillis(properties.getRequestTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + properties.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(buildRequestBody(request), StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<Stream<String>> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofLines());
            try (Stream<String> lines = response.body()) {
                if (response.statusCode() != 200) {
                    String errorBody = lines.limit(20).collect(Collectors.joining("\n"));
                    throw new AgentLlmException(
                            "智谱 GLM 接口返回 HTTP " + response.statusCode() + formatErrorBody(errorBody),
                            response.statusCode());
                }
                return parseStream(lines, safeListener);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AgentLlmException("调用智谱 GLM 被中断", e);
        } catch (IOException e) {
            throw new AgentLlmException("调用智谱 GLM 失败: " + e.getMessage(), e);
        }
    }

    private String chatCompletionsUrl() {
        String baseUrl = StringUtils.hasText(properties.getBaseUrl()) ? properties.getBaseUrl().trim() : DEFAULT_BASE_URL;
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl + "/chat/completions";
    }

    private String buildRequestBody(LlmChatRequest request) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", properties.getModel());
        root.put("stream", true);
        root.put("max_tokens", properties.getMaxTokens());
        root.put("temperature", properties.getTemperature());
        // GLM-4-Flash 不支持 thinking 参数，关闭时不传该字段
        if (properties.isThinkingEnabled()) {
            root.putObject("thinking").put("type", "enabled");
        }

        ArrayNode messagesNode = root.putArray("messages");
        for (LlmMessage message : request.messages()) {
            if (message == null) {
                continue;
            }
            ObjectNode mn = messagesNode.addObject();
            mn.put("role", message.role());
            if (message.content() != null) {
                mn.put("content", message.content());
            } else if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
                mn.put("content", "");
            }
            if (StringUtils.hasText(message.toolCallId())) {
                mn.put("tool_call_id", message.toolCallId());
            }
            if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
                ArrayNode toolCallsNode = mn.putArray("tool_calls");
                for (LlmToolCall toolCall : message.toolCalls()) {
                    ObjectNode tcNode = toolCallsNode.addObject();
                    tcNode.put("id", toolCall.id());
                    tcNode.put("type", "function");
                    ObjectNode fnNode = tcNode.putObject("function");
                    fnNode.put("name", toolCall.name());
                    fnNode.put("arguments", toolCall.arguments() == null ? "{}" : toolCall.arguments());
                }
            }
        }

        if (request.tools() != null && !request.tools().isEmpty()) {
            ArrayNode toolsNode = root.putArray("tools");
            for (LlmTool tool : request.tools()) {
                if (tool == null) {
                    continue;
                }
                ObjectNode toolNode = toolsNode.addObject();
                toolNode.put("type", "function");
                ObjectNode fnNode = toolNode.putObject("function");
                fnNode.put("name", tool.name());
                fnNode.put("description", tool.description() == null ? "" : tool.description());
                if (tool.parameters() != null) {
                    fnNode.set("parameters", objectMapper.valueToTree(tool.parameters()));
                }
            }
        }

        try {
            return objectMapper.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new AgentLlmException("序列化 LLM 请求失败", e);
        }
    }

    private LlmChatResponse parseStream(Stream<String> lines, LlmStreamListener listener) {
        StringBuilder content = new StringBuilder();
        Map<Integer, ToolCallAccumulator> toolCalls = new TreeMap<>();
        String finishReason = null;
        LlmUsage usage = null;

        Iterator<String> iterator = lines.iterator();
        while (iterator.hasNext()) {
            String line = iterator.next();
            if (line == null) {
                continue;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith(":") || !trimmed.startsWith("data:")) {
                continue;
            }
            String data = trimmed.substring(5).trim();
            if (data.isEmpty()) {
                continue;
            }
            if ("[DONE]".equals(data)) {
                break;
            }

            JsonNode node;
            try {
                node = objectMapper.readTree(data);
            } catch (JsonProcessingException e) {
                throw new AgentLlmException("解析智谱 GLM 流式响应失败: " + truncate(data, 200), e);
            }
            if (node.has("error")) {
                JsonNode error = node.get("error");
                String errorMessage = error.path("message").asText(error.toString());
                throw new AgentLlmException("智谱 GLM 流式错误: " + errorMessage);
            }

            JsonNode choices = node.path("choices");
            if (choices.isArray() && !choices.isEmpty()) {
                JsonNode choice = choices.get(0);
                JsonNode delta = choice.path("delta");

                JsonNode contentNode = delta.path("content");
                if (contentNode.isTextual()) {
                    String text = contentNode.asText();
                    if (!text.isEmpty()) {
                        content.append(text);
                        listener.onContentDelta(text);
                    }
                }

                JsonNode deltaToolCalls = delta.path("tool_calls");
                if (deltaToolCalls.isArray()) {
                    for (JsonNode tc : deltaToolCalls) {
                        int index = tc.path("index").asInt(0);
                        ToolCallAccumulator accumulator = toolCalls.computeIfAbsent(index, k -> new ToolCallAccumulator());
                        if (tc.hasNonNull("id") && !tc.get("id").asText().isEmpty()) {
                            accumulator.id = tc.get("id").asText();
                        }
                        JsonNode fn = tc.path("function");
                        if (fn.hasNonNull("name")) {
                            String nameFragment = fn.get("name").asText();
                            if (!nameFragment.isEmpty()) {
                                String current = accumulator.name.toString();
                                if (current.isEmpty() || (!current.equals(nameFragment) && !current.endsWith(nameFragment))) {
                                    accumulator.name.append(nameFragment);
                                }
                            }
                        }
                        if (fn.hasNonNull("arguments")) {
                            accumulator.arguments.append(fn.get("arguments").asText());
                        }
                    }
                }

                JsonNode finishNode = choice.path("finish_reason");
                if (finishNode.isTextual() && !finishNode.asText().isBlank()) {
                    finishReason = finishNode.asText();
                }
            }

            JsonNode usageNode = node.path("usage");
            if (usageNode.isObject() && (usageNode.has("total_tokens") || usageNode.has("prompt_tokens"))) {
                usage = new LlmUsage(
                        intOrNull(usageNode, "prompt_tokens"),
                        intOrNull(usageNode, "completion_tokens"),
                        intOrNull(usageNode, "total_tokens")
                );
            }
        }

        List<LlmToolCall> assembledToolCalls = new ArrayList<>();
        for (ToolCallAccumulator accumulator : toolCalls.values()) {
            assembledToolCalls.add(new LlmToolCall(
                    accumulator.id == null ? "" : accumulator.id,
                    accumulator.name.toString(),
                    accumulator.arguments.toString()
            ));
        }
        return new LlmChatResponse(content.toString(), assembledToolCalls, finishReason, usage);
    }

    private Integer intOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isNumber() ? value.asInt() : null;
    }

    private String formatErrorBody(String body) {
        if (!StringUtils.hasText(body)) {
            return "";
        }
        return ": " + truncate(body.trim(), 500);
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength) + "...";
    }

    private static class ToolCallAccumulator {
        private String id;
        private final StringBuilder name = new StringBuilder();
        private final StringBuilder arguments = new StringBuilder();
    }
}
