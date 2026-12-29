package com.microsoft.aediumbackend.agent.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
public class AgentSseWriter {

    private final SseEmitter emitter;
    private final ObjectMapper objectMapper;
    private boolean closed;
    private boolean completed;

    public AgentSseWriter(SseEmitter emitter, ObjectMapper objectMapper) {
        this.emitter = emitter;
        this.objectMapper = objectMapper;
    }

    public synchronized boolean send(String eventName, Object payload) {
        if (closed) {
            return false;
        }
        try {
            String json = objectMapper.writeValueAsString(payload);
            emitter.send(SseEmitter.event().name(eventName)
                    .data(json.getBytes(StandardCharsets.UTF_8), MediaType.APPLICATION_JSON));
            return true;
        } catch (Exception e) {
            closed = true;
            log.debug("agent sse send failed: event={}, errorType={}", eventName, e.getClass().getSimpleName());
            return false;
        }
    }

    public synchronized void sendError(int code, String message) {
        if (closed) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        send("error", payload);
    }

    public synchronized void complete() {
        if (completed) {
            return;
        }
        completed = true;
        closed = true;
        try {
            emitter.complete();
        } catch (Exception e) {
            log.debug("agent sse complete failed: errorType={}", e.getClass().getSimpleName());
        }
    }

    public synchronized void close() {
        closed = true;
    }

    public synchronized boolean isClosed() {
        return closed;
    }
}
