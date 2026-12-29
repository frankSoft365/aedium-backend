package com.microsoft.aediumbackend.agent.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.agent.entity.AgentMessage;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import com.microsoft.aediumbackend.agent.mapper.AgentConversationMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentMessageMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentPendingActionMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent 审计保留清理任务测试")
class AgentRetentionJobTest {

    @Mock
    private AgentPendingActionMapper actionMapper;
    @Mock
    private AgentConversationMapper conversationMapper;
    @Mock
    private AgentMessageMapper messageMapper;

    private AgentChatProperties properties;
    private AgentRetentionJob job;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AgentPendingAction.class);
        TableInfoHelper.initTableInfo(assistant, AgentMessage.class);
    }

    @BeforeEach
    void setUp() {
        properties = new AgentChatProperties();
        job = new AgentRetentionJob(actionMapper, conversationMapper, messageMapper, properties);
    }

    @Test
    @DisplayName("按90天清理动作、按30天清理软删会话及其消息")
    void purge_usesConfiguredRetentionWindows() {
        when(actionMapper.delete(any())).thenReturn(2);
        when(conversationMapper.selectPurgeableIds(any())).thenReturn(List.of(10L, 11L));
        when(messageMapper.delete(any())).thenReturn(6);
        when(conversationMapper.purgeDeletedBefore(any())).thenReturn(2);

        LocalDateTime before = LocalDateTime.now();
        job.purge();
        LocalDateTime after = LocalDateTime.now();

        ArgumentCaptor<LocalDateTime> actionCutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(conversationMapper).selectPurgeableIds(actionCutoff.capture());
        assertTrue(actionCutoff.getValue().isAfter(before.minusDays(30).minusSeconds(1)));
        assertTrue(actionCutoff.getValue().isBefore(after.minusDays(30).plusSeconds(1)));
        verify(conversationMapper).purgeDeletedBefore(actionCutoff.getValue());
        verify(actionMapper).delete(any());
        verify(messageMapper).delete(any());
    }

    @Test
    @DisplayName("无可清理会话时不触发消息删除")
    void purge_skipsMessageDeleteWhenNoConversations() {
        when(actionMapper.delete(any())).thenReturn(0);
        when(conversationMapper.selectPurgeableIds(any())).thenReturn(List.of());
        when(conversationMapper.purgeDeletedBefore(any())).thenReturn(0);

        job.purge();

        verify(messageMapper, never()).delete(any());
        verify(conversationMapper).purgeDeletedBefore(any());
    }

    @Test
    @DisplayName("保留天数配置生效于动作清理条件")
    void purge_respectsCustomAuditRetention() {
        properties.setAuditRetentionDays(7);
        when(actionMapper.delete(any())).thenReturn(0);
        when(conversationMapper.selectPurgeableIds(any())).thenReturn(List.of());
        when(conversationMapper.purgeDeletedBefore(any())).thenReturn(0);

        LocalDateTime before = LocalDateTime.now();
        job.purge();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<AgentPendingAction>> wrapperCaptor =
                ArgumentCaptor.forClass((Class) Wrapper.class);
        verify(actionMapper).delete(wrapperCaptor.capture());
        String sqlSegment = wrapperCaptor.getValue().getSqlSegment();
        assertTrue(sqlSegment.contains("create_time"));
        Object cutoff = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>)
                wrapperCaptor.getValue()).getParamNameValuePairs().values().iterator().next();
        assertTrue(((LocalDateTime) cutoff).isAfter(before.minusDays(7).minusSeconds(1)));
    }
}