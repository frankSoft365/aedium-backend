package com.microsoft.aediumbackend.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "agent.llm")
public class AgentLlmProperties {
    private String baseUrl = "https://open.bigmodel.cn/api/paas/v4";
    private String apiKey = "";
    private String model = "glm-4-flash";
    private boolean thinkingEnabled = false;
    private int connectTimeoutMs = 5000;
    private int requestTimeoutMs = 60000;
    private int maxTokens = 2048;
    private double temperature = 0.7;
}
