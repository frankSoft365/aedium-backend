package com.microsoft.aediumbackend.agent.tool;

import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.llm.LlmTool;
import com.microsoft.aediumbackend.agent.llm.LlmToolCall;
import com.microsoft.aediumbackend.agent.service.AgentActionService;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import com.microsoft.aediumbackend.utils.CurrentHold;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Agent 工具注册表测试")
class AgentToolRegistryTest {

    @AfterEach
    void tearDown() {
        CurrentHold.removeId();
    }

    @Test
    @DisplayName("工具执行时绑定当前用户上下文并在结束后恢复")
    void execute_bindsUserContextAndRestores() {
        AtomicReference<Long> seenUserId = new AtomicReference<>();
        AgentTool tool = stubTool("demo_tool", (context, args) -> {
            seenUserId.set(CurrentHold.getCurrentId());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("id", 9007199254740993L);
            result.put("name", "结果");
            return result;
        });
        AgentToolRegistry registry = new AgentToolRegistry(List.of(tool), new AgentChatProperties(), null);
        CurrentHold.setCurrentId(77L);

        AgentToolRegistry.ToolExecution execution = registry.execute(
                new AgentTurnContext(1L, 2L, "turn-1"),
                new LlmToolCall("call-1", "demo_tool", "{}")
        );

        assertEquals(77L, CurrentHold.getCurrentId());
        assertEquals(1L, seenUserId.get());
        assertTrue(execution.success());
        assertTrue(execution.contentJson().contains("\"id\":9007199254740993"));
        assertTrue(execution.contentJson().contains("\"name\":\"结果\""));
        assertEquals("demo_tool", execution.toolName());
        assertTrue(execution.durationMs() >= 0);
    }

    @Test
    @DisplayName("工具定义转换为 LLM 工具描述")
    void llmTools_mapsDefinitions() {
        AgentTool tool = stubTool("demo_tool", (context, args) -> Map.of("ok", true));
        AgentToolRegistry registry = new AgentToolRegistry(List.of(tool), new AgentChatProperties(), null);

        List<LlmTool> tools = registry.llmTools();
        assertEquals(1, tools.size());
        assertEquals("demo_tool", tools.get(0).name());
        assertEquals("demo_tool 描述", tools.get(0).description());
        assertEquals("object", tools.get(0).parameters().get("type"));
    }

    @Test
    @DisplayName("未知工具和非法 JSON 参数返回错误结果")
    void execute_invalidToolAndArguments() {
        AgentToolRegistry registry = new AgentToolRegistry(List.of(stubTool("demo_tool", (c, a) -> Map.of())),
                new AgentChatProperties(), null);

        AgentToolRegistry.ToolExecution unknown = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c1", "not_exists", "{}")
        );
        assertFalse(unknown.success());
        assertTrue(unknown.contentJson().contains("未知工具"));

        AgentToolRegistry.ToolExecution badJson = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c2", "demo_tool", "{invalid")
        );
        assertFalse(badJson.success());
        assertTrue(badJson.contentJson().contains("不是合法 JSON"));

        AgentToolRegistry.ToolExecution nonObject = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c3", "demo_tool", "[]")
        );
        assertFalse(nonObject.success());
        assertTrue(nonObject.contentJson().contains("JSON 对象"));
    }

    @Test
    @DisplayName("业务异常描述与工具异常作为错误信息返回")
    void execute_exceptionMapping() {
        AgentTool businessTool = stubTool("business_tool", (context, args) -> {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "文章不存在或已删除");
        });
        AgentTool runtimeTool = stubTool("runtime_tool", (context, args) -> {
            throw new IllegalStateException("敏感数据库细节");
        });
        AgentToolRegistry registry = new AgentToolRegistry(List.of(businessTool, runtimeTool), new AgentChatProperties(), null);

        AgentToolRegistry.ToolExecution business = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c1", "business_tool", "{}")
        );
        assertFalse(business.success());
        assertTrue(business.contentJson().contains("文章不存在或已删除"));

        AgentToolRegistry.ToolExecution runtime = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c2", "runtime_tool", "{}")
        );
        assertFalse(runtime.success());
        assertTrue(runtime.contentJson().contains("工具执行失败，请稍后重试"));
        assertFalse(runtime.contentJson().contains("敏感数据库细节"));
    }

    @Test
    @DisplayName("工具结果按配置上限截断")
    void execute_truncatesLongResult() {
        AgentTool longTool = stubTool("long_tool", (context, args) -> Map.of("text", "a".repeat(500)));
        AgentChatProperties properties = new AgentChatProperties();
        properties.setToolResultMaxChars(160);
        AgentToolRegistry registry = new AgentToolRegistry(List.of(longTool), properties, null);

        AgentToolRegistry.ToolExecution execution = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c1", "long_tool", "{}")
        );

        assertTrue(execution.success());
        assertEquals(60, execution.contentJson().length());
        assertTrue(execution.contentJson().endsWith("…(结果已截断)"));
    }

    @Test
    @DisplayName("空参数按空对象处理")
    void execute_blankArgumentsTreatedAsEmptyObject() {
        AgentToolRegistry registry = new AgentToolRegistry(List.of(stubTool("demo_tool", (context, args) -> {
            assertTrue(args.isEmpty());
            return Map.of("ok", true);
        })), new AgentChatProperties(), null);

        AgentToolRegistry.ToolExecution execution = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c1", "demo_tool", " ")
        );
        assertTrue(execution.success());
        assertNull(CurrentHold.getCurrentId());
    }

    @Test
    @DisplayName("写工具被拦截：不执行写入，落库提案并返回 PENDING_CONFIRMATION")
    void execute_writeToolInterceptedAsProposal() {
        AtomicReference<Boolean> executed = new AtomicReference<>(false);
        AbstractWriteTool writeTool = new AbstractWriteTool() {
            @Override
            public String name() {
                return "demo_write";
            }

            @Override
            public String description() {
                return "测试写工具";
            }

            @Override
            public Map<String, Object> parameters() {
                return Map.of("type", "object", "properties", Map.of());
            }

            @Override
            public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
                assertEquals(1L, CurrentHold.getCurrentId());
                return new AgentActionDraft(Map.of("targetId", 12L), "给文章点赞", false);
            }

            @Override
            public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
                executed.set(true);
                return Map.of();
            }
        };
        AgentActionService actionService = mock(AgentActionService.class);
        Map<String, Object> proposal = new LinkedHashMap<>();
        proposal.put("actionId", 5L);
        proposal.put("toolName", "demo_write");
        proposal.put("summary", "给文章点赞");
        when(actionService.createProposal(any(), any(), any())).thenReturn(proposal);
        AgentToolRegistry registry = new AgentToolRegistry(List.of(writeTool), new AgentChatProperties(), actionService);
        CurrentHold.setCurrentId(66L);

        AgentToolRegistry.ToolExecution execution = registry.execute(
                new AgentTurnContext(1L, 2L, "turn-1"),
                new LlmToolCall("c1", "demo_write", "{\"targetId\":12}")
        );

        assertTrue(execution.success());
        assertFalse(executed.get());
        assertTrue(execution.contentJson().contains("\"status\":\"PENDING_CONFIRMATION\""));
        assertTrue(execution.contentJson().contains("\"actionId\":5"));
        assertEquals(1, execution.proposals().size());
        assertEquals(5L, execution.proposals().get(0).get("actionId"));
    }

    @Test
    @DisplayName("写工具前置校验失败时返回错误且不落库提案")
    void execute_writeToolValidationFailureNoProposal() {
        AbstractWriteTool writeTool = new AbstractWriteTool() {
            @Override
            public String name() {
                return "demo_write";
            }

            @Override
            public String description() {
                return "测试写工具";
            }

            @Override
            public Map<String, Object> parameters() {
                return Map.of("type", "object", "properties", Map.of());
            }

            @Override
            public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
                throw new AgentToolException("文章不存在或已删除");
            }

            @Override
            public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
                return Map.of();
            }
        };
        AgentActionService actionService = mock(AgentActionService.class);
        AgentToolRegistry registry = new AgentToolRegistry(List.of(writeTool), new AgentChatProperties(), actionService);

        AgentToolRegistry.ToolExecution execution = registry.execute(
                new AgentTurnContext(1L, 2L, "turn"),
                new LlmToolCall("c1", "demo_write", "{}")
        );

        assertFalse(execution.success());
        assertTrue(execution.contentJson().contains("文章不存在或已删除"));
        assertTrue(execution.proposals().isEmpty());
        verify(actionService, never()).createProposal(any(), any(), any());
    }

    private AgentTool stubTool(String name, ToolBody body) {
        return new AgentTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return name + " 描述";
            }

            @Override
            public Map<String, Object> parameters() {
                return Map.of("type", "object", "properties", Map.of());
            }

            @Override
            public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
                return body.execute(context, arguments);
            }
        };
    }

    @FunctionalInterface
    private interface ToolBody {
        Object execute(AgentTurnContext context, Map<String, Object> arguments);
    }
}
