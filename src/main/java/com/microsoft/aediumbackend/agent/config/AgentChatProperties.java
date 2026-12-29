package com.microsoft.aediumbackend.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "agent.chat")
public class AgentChatProperties {
    private int historyWindow = 20;
    private int toolResultMaxChars = 8000;
    private int maxModelSteps = 6;
    private int maxToolCalls = 8;
    private long turnTimeoutMs = 60000;
    private int actionExpireMinutes = 10;
    private int rateLimitPerMinute = 10;
    private int rateLimitPerDay = 200;
    private int auditRetentionDays = 90;
    private int deletedConversationRetentionDays = 30;
}
