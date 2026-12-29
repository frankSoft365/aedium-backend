package com.microsoft.aediumbackend.agent.tool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.context.AgentUserContext;
import com.microsoft.aediumbackend.agent.llm.LlmTool;
import com.microsoft.aediumbackend.agent.llm.LlmToolCall;
import com.microsoft.aediumbackend.agent.service.AgentActionService;
import com.microsoft.aediumbackend.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
public class AgentToolRegistry {

    private final Map<String, AgentTool> tools;
    private final AgentChatProperties properties;
    private final AgentActionService actionService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AgentToolRegistry(List<AgentTool> toolList, AgentChatProperties properties,
                             AgentActionService actionService) {
        this.properties = properties;
        this.actionService = actionService;
        this.tools = new LinkedHashMap<>();
        if (toolList != null) {
            for (AgentTool tool : toolList) {
                AgentTool previous = this.tools.put(tool.name(), tool);
                if (previous != null) {
                    throw new IllegalStateException("重复注册 Agent 工具: " + tool.name());
                }
            }
        }
    }

    public List<LlmTool> llmTools() {
        return tools.values().stream()
                .map(tool -> new LlmTool(tool.name(), tool.description(), tool.parameters()))
                .toList();
    }

    public ToolExecution execute(AgentTurnContext context, LlmToolCall call) {
        long start = System.nanoTime();
        String toolName = call == null || call.name() == null ? "" : call.name();
        AgentTool tool = tools.get(toolName);
        if (tool == null) {
            return finishError(context, toolName, start, "未知工具：" + toolName);
        }

        Map<String, Object> arguments;
        try {
            arguments = parseArguments(call.arguments());
        } catch (IllegalArgumentException e) {
            return finishError(context, toolName, start, e.getMessage());
        }

        try {
            if (tool instanceof AbstractWriteTool writeTool) {
                return executeWriteTool(context, writeTool, arguments, start);
            }
            Object raw = AgentUserContext.callAs(context.getUserId(), () -> tool.execute(context, arguments));
            String json = serializeResult(raw);
            int maxChars = Math.max(50, properties.getToolResultMaxChars() - 100);
            String suffix = "…(结果已截断)";
            if (json.length() > maxChars) {
                json = json.substring(0, Math.max(0, maxChars - suffix.length())) + suffix;
            }
            long durationMs = (System.nanoTime() - start) / 1_000_000;
            log.info("agent tool call: conversationId={}, turnId={}, toolName={}, success=true, durationMs={}",
                    context.getConversationId(), context.getTurnId(), toolName, durationMs);
            return new ToolExecution(toolName, true, json, durationMs);
        } catch (BusinessException e) {
            String message = firstNonBlank(e.getDescription(), e.getMessage(), "工具执行失败");
            return finishError(context, toolName, start, message);
        } catch (AgentToolException | IllegalArgumentException e) {
            return finishError(context, toolName, start, firstNonBlank(e.getMessage(), "工具执行失败"));
        } catch (Exception e) {
            log.error("agent tool execution error: conversationId={}, turnId={}, toolName={}, errorType={}",
                    context.getConversationId(), context.getTurnId(), toolName, e.getClass().getSimpleName());
            return finishError(context, toolName, start, "工具执行失败，请稍后重试");
        }
    }

    private ToolExecution executeWriteTool(AgentTurnContext context, AbstractWriteTool writeTool,
                                           Map<String, Object> arguments, long start) {
        Map<String, Object> proposal = AgentUserContext.callAs(context.getUserId(),
                () -> actionService.createProposal(context, writeTool, writeTool.prepare(context, arguments)));
        Map<String, Object> modelResult = new LinkedHashMap<>();
        modelResult.put("status", "PENDING_CONFIRMATION");
        modelResult.put("actionId", proposal.get("actionId"));
        modelResult.put("summary", proposal.get("summary"));
        modelResult.put("message", "已生成待确认操作，等待用户在界面上确认后才执行");
        String json;
        try {
            json = objectMapper.writeValueAsString(modelResult);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化提案结果失败", e);
        }
        long durationMs = (System.nanoTime() - start) / 1_000_000;
        log.info("agent write tool proposed: conversationId={}, turnId={}, toolName={}, actionId={}, durationMs={}",
                context.getConversationId(), context.getTurnId(), writeTool.name(),
                proposal.get("actionId"), durationMs);
        return new ToolExecution(writeTool.name(), true, json, durationMs, List.of(proposal));
    }

    private Map<String, Object> parseArguments(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            JsonNode node = objectMapper.readTree(arguments);
            if (node == null || node.isNull()) {
                return new LinkedHashMap<>();
            }
            if (!node.isObject()) {
                throw new IllegalArgumentException("工具参数必须是 JSON 对象");
            }
            return objectMapper.convertValue(node, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("工具参数不是合法 JSON");
        }
    }

    private String serializeResult(Object raw) {
        if (raw == null) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(raw);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化工具结果失败", e);
        }
    }

    private ToolExecution finishError(AgentTurnContext context, String toolName, long startNanos, String message) {
        String safeMessage = firstNonBlank(message, "工具执行失败");
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("error", safeMessage);
        String json;
        try {
            json = objectMapper.writeValueAsString(error);
        } catch (JsonProcessingException e) {
            json = "{\"error\":\"工具执行失败\"}";
        }
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("agent tool call: conversationId={}, turnId={}, toolName={}, success=false, durationMs={}",
                context.getConversationId(), context.getTurnId(), toolName, durationMs);
        return new ToolExecution(toolName, false, json, durationMs);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return null;
    }

    public record ToolExecution(String toolName, boolean success, String contentJson, long durationMs,
                                List<Map<String, Object>> proposals) {

        public ToolExecution(String toolName, boolean success, String contentJson, long durationMs) {
            this(toolName, success, contentJson, durationMs, List.of());
        }
    }
}
