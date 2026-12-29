package com.microsoft.aediumbackend.agent.service;

import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;

@Component
public class AgentRateLimiter {

    private static final String MINUTE_KEY_PREFIX = "agent:rl:minute:";
    private static final String DAY_KEY_PREFIX = "agent:rl:day:";

    private final StringRedisTemplate redisTemplate;
    private final AgentChatProperties chatProperties;

    public AgentRateLimiter(StringRedisTemplate redisTemplate, AgentChatProperties chatProperties) {
        this.redisTemplate = redisTemplate;
        this.chatProperties = chatProperties;
    }

    public void checkTurn(Long userId) {
        int minuteLimit = chatProperties.getRateLimitPerMinute();
        if (minuteLimit > 0) {
            String minuteKey = MINUTE_KEY_PREFIX + userId + ":" + System.currentTimeMillis() / 60000;
            if (increment(minuteKey, Duration.ofMinutes(2)) > minuteLimit) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "提问过于频繁，每分钟最多" + minuteLimit + "轮，请稍后再试");
            }
        }
        int dayLimit = chatProperties.getRateLimitPerDay();
        if (dayLimit > 0) {
            String dayKey = DAY_KEY_PREFIX + userId + ":" + LocalDate.now();
            if (increment(dayKey, Duration.ofDays(2)) > dayLimit) {
                throw new BusinessException(ErrorCode.PARAM_ERROR,
                        "今日提问次数已达上限（每天最多" + dayLimit + "轮），请明天再来");
            }
        }
    }

    private long increment(String key, Duration ttl) {
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, ttl);
        }
        return count == null ? 0L : count;
    }
}