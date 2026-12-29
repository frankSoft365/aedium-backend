package com.microsoft.aediumbackend.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.agent.entity.AgentMessage;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import com.microsoft.aediumbackend.agent.mapper.AgentConversationMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentMessageMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentPendingActionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
public class AgentRetentionJob {

    private final AgentPendingActionMapper actionMapper;
    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentChatProperties chatProperties;

    public AgentRetentionJob(AgentPendingActionMapper actionMapper,
                             AgentConversationMapper conversationMapper,
                             AgentMessageMapper messageMapper,
                             AgentChatProperties chatProperties) {
        this.actionMapper = actionMapper;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.chatProperties = chatProperties;
    }

    @Scheduled(cron = "${agent.chat.retention-cron:0 0 4 * * *}")
    public void purge() {
        LocalDateTime now = LocalDateTime.now();

        LocalDateTime actionCutoff = now.minusDays(Math.max(1, chatProperties.getAuditRetentionDays()));
        LambdaQueryWrapper<AgentPendingAction> actionWrapper = new LambdaQueryWrapper<>();
        actionWrapper.lt(AgentPendingAction::getCreateTime, actionCutoff);
        int actions = actionMapper.delete(actionWrapper);

        LocalDateTime conversationCutoff =
                now.minusDays(Math.max(1, chatProperties.getDeletedConversationRetentionDays()));
        List<Long> conversationIds = conversationMapper.selectPurgeableIds(conversationCutoff);
        int messages = 0;
        if (conversationIds != null && !conversationIds.isEmpty()) {
            LambdaQueryWrapper<AgentMessage> messageWrapper = new LambdaQueryWrapper<>();
            messageWrapper.in(AgentMessage::getConversationId, conversationIds);
            messages = messageMapper.delete(messageWrapper);
        }
        int conversations = conversationMapper.purgeDeletedBefore(conversationCutoff);

        log.info("agent retention purge done: actions={}, conversations={}, messages={}",
                actions, conversations, messages);
    }
}