package com.microsoft.aediumbackend.agent.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;

@Component
public class AgentMetrics {

    private final MeterRegistry registry;

    public AgentMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordTurn(String finishReason) {
        registry.counter("agent.chat.turns", "finishReason", tag(finishReason)).increment();
    }

    public void recordRejected(String reason) {
        registry.counter("agent.chat.rejected", "reason", tag(reason)).increment();
    }

    public void recordFirstToken(long durationMs) {
        registry.timer("agent.chat.first_token").record(Duration.ofMillis(Math.max(0, durationMs)));
    }

    public void recordLlmCall(String result, long durationMs) {
        registry.timer("agent.llm.call", "result", tag(result))
                .record(Duration.ofMillis(Math.max(0, durationMs)));
    }

    public void recordToolCall(String toolName, boolean success) {
        registry.counter("agent.tool.calls", "tool", tag(toolName), "success", String.valueOf(success)).increment();
    }

    public void recordActionProposed(String toolName) {
        registry.counter("agent.actions.proposed", "tool", tag(toolName)).increment();
    }

    public void recordActionTransition(String toolName, String status) {
        registry.counter("agent.actions.transitions", "tool", tag(toolName), "status", tag(status)).increment();
    }

    private String tag(String value) {
        return StringUtils.hasText(value) ? value : "unknown";
    }
}