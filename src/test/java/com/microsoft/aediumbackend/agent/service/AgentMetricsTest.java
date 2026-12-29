package com.microsoft.aediumbackend.agent.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("Agent 监控指标测试")
class AgentMetricsTest {

    private SimpleMeterRegistry registry;
    private AgentMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new AgentMetrics(registry);
    }

    @Test
    @DisplayName("轮次/拒绝/工具/提案/迁移计数带正确标签")
    void counters_carryTags() {
        metrics.recordTurn("stop");
        metrics.recordTurn("stop");
        metrics.recordTurn("timeout");
        metrics.recordRejected("rate_limit");
        metrics.recordRejected("busy");
        metrics.recordToolCall("search_articles", true);
        metrics.recordToolCall("search_articles", false);
        metrics.recordActionProposed("like_article");
        metrics.recordActionTransition("like_article", "EXECUTED");
        metrics.recordActionTransition("like_article", "FAILED");

        assertEquals(2.0, registry.counter("agent.chat.turns", "finishReason", "stop").count());
        assertEquals(1.0, registry.counter("agent.chat.turns", "finishReason", "timeout").count());
        assertEquals(1.0, registry.counter("agent.chat.rejected", "reason", "rate_limit").count());
        assertEquals(1.0, registry.counter("agent.chat.rejected", "reason", "busy").count());
        assertEquals(1.0, registry.counter("agent.tool.calls", "tool", "search_articles", "success", "true").count());
        assertEquals(1.0, registry.counter("agent.tool.calls", "tool", "search_articles", "success", "false").count());
        assertEquals(1.0, registry.counter("agent.actions.proposed", "tool", "like_article").count());
        assertEquals(1.0, registry.counter("agent.actions.transitions", "tool", "like_article", "status", "EXECUTED").count());
        assertEquals(1.0, registry.counter("agent.actions.transitions", "tool", "like_article", "status", "FAILED").count());
    }

    @Test
    @DisplayName("首Token与LLM耗时记录为Timer，空标签归为unknown")
    void timers_recordDuration() {
        metrics.recordFirstToken(120);
        metrics.recordFirstToken(-5);
        metrics.recordLlmCall("success", 300);
        metrics.recordLlmCall(null, 100);
        metrics.recordTurn(null);

        assertEquals(2, registry.timer("agent.chat.first_token").count());
        assertEquals(1, registry.timer("agent.llm.call", "result", "success").count());
        assertEquals(1, registry.timer("agent.llm.call", "result", "unknown").count());
        assertEquals(1.0, registry.counter("agent.chat.turns", "finishReason", "unknown").count());
    }
}