package com.microsoft.aediumbackend.agent.service;

import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent 用户级限流测试")
class AgentRateLimiterTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private AgentChatProperties properties;
    private AgentRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        properties = new AgentChatProperties();
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        rateLimiter = new AgentRateLimiter(redisTemplate, properties);
    }

    @Test
    @DisplayName("额度内放行，首次计数设置过期时间")
    void withinLimit_passesAndSetsTtl() {
        when(valueOperations.increment(startsWith("agent:rl:minute:1:"))).thenReturn(1L);
        when(valueOperations.increment(startsWith("agent:rl:day:1:"))).thenReturn(5L);

        assertDoesNotThrow(() -> rateLimiter.checkTurn(1L));

        verify(redisTemplate).expire(startsWith("agent:rl:minute:1:"), any(Duration.class));
        verify(redisTemplate, never()).expire(startsWith("agent:rl:day:1:"), any(Duration.class));
    }

    @Test
    @DisplayName("超过每分钟上限拒绝，返回400000")
    void minuteLimitExceeded_rejected() {
        when(valueOperations.increment(startsWith("agent:rl:minute:1:"))).thenReturn(11L);

        BusinessException e = assertThrows(BusinessException.class, () -> rateLimiter.checkTurn(1L));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), e.getCode());
        verify(valueOperations, never()).increment(startsWith("agent:rl:day:"));
    }

    @Test
    @DisplayName("超过每日上限拒绝，返回400000")
    void dayLimitExceeded_rejected() {
        when(valueOperations.increment(startsWith("agent:rl:minute:1:"))).thenReturn(3L);
        when(valueOperations.increment(startsWith("agent:rl:day:1:"))).thenReturn(201L);

        BusinessException e = assertThrows(BusinessException.class, () -> rateLimiter.checkTurn(1L));
        assertEquals(ErrorCode.PARAM_ERROR.getCode(), e.getCode());
    }

    @Test
    @DisplayName("限额配置为0时关闭对应窗口")
    void zeroLimit_disablesWindow() {
        properties.setRateLimitPerMinute(0);
        properties.setRateLimitPerDay(0);

        assertDoesNotThrow(() -> rateLimiter.checkTurn(1L));
        verify(valueOperations, never()).increment(anyString());
    }
}