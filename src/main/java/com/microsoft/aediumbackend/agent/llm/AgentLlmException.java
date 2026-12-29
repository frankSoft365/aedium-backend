package com.microsoft.aediumbackend.agent.llm;

public class AgentLlmException extends RuntimeException {

    private final Integer httpStatus;

    public AgentLlmException(String message) {
        this(message, null, null);
    }

    public AgentLlmException(String message, Throwable cause) {
        this(message, null, cause);
    }

    public AgentLlmException(String message, Integer httpStatus) {
        this(message, httpStatus, null);
    }

    private AgentLlmException(String message, Integer httpStatus, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }
}
