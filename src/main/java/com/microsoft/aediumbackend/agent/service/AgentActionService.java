package com.microsoft.aediumbackend.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.microsoft.aediumbackend.agent.config.AgentChatProperties;
import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentActionBriefVO;
import com.microsoft.aediumbackend.agent.dto.AgentActionVO;
import com.microsoft.aediumbackend.agent.dto.AgentMessageVO;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import com.microsoft.aediumbackend.agent.mapper.AgentPendingActionMapper;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentTime;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AgentActionService {

    private static final int SUMMARY_MAX = 500;
    private static final int ERROR_MESSAGE_MAX = 500;

    private final AgentPendingActionMapper actionMapper;
    private final Map<String, AbstractWriteTool> writeTools;
    private final AgentChatProperties chatProperties;
    private final AgentMetrics metrics;

    public AgentActionService(AgentPendingActionMapper actionMapper,
                              List<AgentTool> tools,
                              AgentChatProperties chatProperties,
                              AgentMetrics metrics) {
        this.actionMapper = actionMapper;
        this.chatProperties = chatProperties;
        this.metrics = metrics;
        this.writeTools = new LinkedHashMap<>();
        if (tools != null) {
            for (AgentTool tool : tools) {
                if (tool instanceof AbstractWriteTool writeTool) {
                    this.writeTools.put(tool.name(), writeTool);
                }
            }
        }
    }

    /**
     * 编排层入口：把写工具提案落库为 PENDING 动作，返回 SSE action_proposal 事件负载。
     * 返回的 Map 中 actionId 为数值，供工具结果回传给模型。
     */
    public Map<String, Object> createProposal(AgentTurnContext context, AbstractWriteTool tool,
                                              AgentActionDraft draft) {
        if (context.getAssistantMessageId() == null) {
            throw new IllegalStateException("缺少助手消息ID，无法创建待确认动作");
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireTime = now.plusMinutes(Math.max(1, chatProperties.getActionExpireMinutes()));

        AgentPendingAction action = new AgentPendingAction();
        action.setConversationId(context.getConversationId());
        action.setMessageId(context.getAssistantMessageId());
        action.setUserId(context.getUserId());
        action.setToolName(tool.name());
        action.setParams(new LinkedHashMap<>(draft.params()));
        action.setPreviewSummary(truncate(draft.previewSummary(), SUMMARY_MAX));
        action.setStatus(AgentPendingAction.STATUS_PENDING);
        action.setExpireTime(expireTime);
        actionMapper.insert(action);
        metrics.recordActionProposed(tool.name());

        log.info("agent action proposed: conversationId={}, actionId={}, toolName={}, userId={}",
                context.getConversationId(), action.getId(), tool.name(), context.getUserId());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actionId", action.getId());
        payload.put("toolName", tool.name());
        payload.put("summary", action.getPreviewSummary());
        payload.put("params", draft.params());
        payload.put("editable", draft.editable());
        payload.put("expireAt", AgentTime.format(expireTime));
        return payload;
    }

    public AgentPendingAction requireOwned(Long userId, Long actionId) {
        AgentPendingAction action = actionId == null ? null : actionMapper.selectById(actionId);
        if (action == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "动作不存在");
        }
        if (!action.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NO_AUTH, "无权限访问该动作");
        }
        return action;
    }

    /**
     * 确认执行。幂等：重复确认返回当前状态与结果；并发确认由条件更新保证只有一个生效。
     */
    public AgentPendingAction confirm(Long userId, Long actionId, String editContent) {
        AgentPendingAction action = requireOwned(userId, actionId);
        if (!AgentPendingAction.STATUS_PENDING.equals(action.getStatus())) {
            return action;
        }
        if (editContent != null && !editContent.isBlank() && !isEditable(action.getToolName())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该操作不支持修改内容");
        }
        if (action.getExpireTime() != null && action.getExpireTime().isBefore(LocalDateTime.now())) {
            markExpired(action);
            throw new BusinessException(ErrorCode.PARAM_ERROR, "操作已过期，请重新发起");
        }

        Map<String, Object> execParams = new LinkedHashMap<>(
                action.getParams() == null ? Map.of() : action.getParams());
        if (editContent != null && !editContent.isBlank()) {
            execParams.put("content", editContent.trim());
        }

        if (!claimExecuting(action.getId(), userId)) {
            AgentPendingAction latest = actionMapper.selectById(actionId);
            return latest == null ? action : latest;
        }

        AbstractWriteTool tool = writeTools.get(action.getToolName());
        if (tool == null) {
            markFailed(action, execParams, "写工具未注册：" + action.getToolName());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "操作执行失败，请稍后重试");
        }

        try {
            Map<String, Object> result = tool.executeConfirmed(userId, execParams);
            markExecuted(action.getId(), execParams, result);
            metrics.recordActionTransition(action.getToolName(), AgentPendingAction.STATUS_EXECUTED);
            log.info("agent action executed: actionId={}, toolName={}, userId={}",
                    actionId, action.getToolName(), userId);
        } catch (BusinessException e) {
            markFailed(action, execParams, firstNonBlank(e.getDescription(), e.getMessage()));
            throw e;
        } catch (Exception e) {
            log.error("agent action execution error: actionId={}, toolName={}, errorType={}",
                    actionId, action.getToolName(), e.getClass().getSimpleName());
            markFailed(action, execParams, "执行失败");
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "操作执行失败，请稍后重试");
        }

        AgentPendingAction latest = actionMapper.selectById(actionId);
        return latest == null ? action : latest;
    }

    public AgentPendingAction cancel(Long userId, Long actionId) {
        AgentPendingAction action = requireOwned(userId, actionId);
        if (AgentPendingAction.STATUS_CANCELLED.equals(action.getStatus())) {
            return action;
        }
        if (!AgentPendingAction.STATUS_PENDING.equals(action.getStatus())) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "该操作已" + statusText(action.getStatus()) + "，无法取消");
        }
        LambdaUpdateWrapper<AgentPendingAction> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(AgentPendingAction::getId, actionId)
                .eq(AgentPendingAction::getUserId, userId)
                .eq(AgentPendingAction::getStatus, AgentPendingAction.STATUS_PENDING)
                .set(AgentPendingAction::getStatus, AgentPendingAction.STATUS_CANCELLED);
        if (actionMapper.update(null, wrapper) == 0) {
            AgentPendingAction latest = actionMapper.selectById(actionId);
            if (latest != null && AgentPendingAction.STATUS_PENDING.equals(latest.getStatus())) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "取消失败，请重试");
            }
            return latest == null ? action : latest;
        }
        action.setStatus(AgentPendingAction.STATUS_CANCELLED);
        metrics.recordActionTransition(action.getToolName(), AgentPendingAction.STATUS_CANCELLED);
        return action;
    }

    /**
     * 消息历史回填动作最新状态。
     */
    public void fillActions(List<AgentMessageVO> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        List<Long> messageIds = messages.stream().map(AgentMessageVO::getId).filter(java.util.Objects::nonNull).toList();
        if (messageIds.isEmpty()) {
            return;
        }
        LambdaQueryWrapper<AgentPendingAction> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(AgentPendingAction::getMessageId, messageIds).orderByAsc(AgentPendingAction::getId);
        Map<Long, List<AgentActionBriefVO>> grouped = actionMapper.selectList(wrapper).stream()
                .collect(Collectors.groupingBy(AgentPendingAction::getMessageId,
                        LinkedHashMap::new,
                        Collectors.mapping(this::toBrief, Collectors.toList())));
        for (AgentMessageVO message : messages) {
            message.setActions(grouped.getOrDefault(message.getId(), List.of()));
        }
    }

    public boolean isEditable(String toolName) {
        AbstractWriteTool tool = writeTools.get(toolName);
        return tool != null && tool.editable();
    }

    public AgentActionVO toVO(AgentPendingAction action) {
        if (action == null) {
            return null;
        }
        AgentActionVO vo = new AgentActionVO();
        vo.setId(action.getId());
        vo.setConversationId(action.getConversationId());
        vo.setMessageId(action.getMessageId());
        vo.setToolName(action.getToolName());
        vo.setParams(action.getParams());
        vo.setPreviewSummary(action.getPreviewSummary());
        vo.setStatus(action.getStatus());
        vo.setEditable(isEditable(action.getToolName()));
        vo.setExecutedParams(action.getExecutedParams());
        vo.setResult(action.getResult());
        vo.setErrorMessage(action.getErrorMessage());
        vo.setExpireAt(action.getExpireTime());
        vo.setExecutedAt(action.getExecutedAt());
        return vo;
    }

    private AgentActionBriefVO toBrief(AgentPendingAction action) {
        return new AgentActionBriefVO(action.getId(), action.getToolName(), action.getPreviewSummary(),
                action.getStatus(), action.getExpireTime());
    }

    private boolean claimExecuting(Long actionId, Long userId) {
        LambdaUpdateWrapper<AgentPendingAction> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(AgentPendingAction::getId, actionId)
                .eq(AgentPendingAction::getUserId, userId)
                .eq(AgentPendingAction::getStatus, AgentPendingAction.STATUS_PENDING)
                .set(AgentPendingAction::getStatus, AgentPendingAction.STATUS_EXECUTING);
        return actionMapper.update(null, wrapper) > 0;
    }

    private void markExpired(AgentPendingAction action) {
        LambdaUpdateWrapper<AgentPendingAction> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(AgentPendingAction::getId, action.getId())
                .eq(AgentPendingAction::getStatus, AgentPendingAction.STATUS_PENDING)
                .set(AgentPendingAction::getStatus, AgentPendingAction.STATUS_EXPIRED);
        if (actionMapper.update(null, wrapper) > 0) {
            metrics.recordActionTransition(action.getToolName(), AgentPendingAction.STATUS_EXPIRED);
        }
    }

    private void markExecuted(Long actionId, Map<String, Object> executedParams, Map<String, Object> result) {
        AgentPendingAction update = new AgentPendingAction();
        update.setId(actionId);
        update.setStatus(AgentPendingAction.STATUS_EXECUTED);
        update.setExecutedParams(executedParams);
        update.setResult(result);
        update.setExecutedAt(LocalDateTime.now());
        actionMapper.updateById(update);
    }

    private void markFailed(AgentPendingAction action, Map<String, Object> executedParams, String reason) {
        AgentPendingAction update = new AgentPendingAction();
        update.setId(action.getId());
        update.setStatus(AgentPendingAction.STATUS_FAILED);
        update.setExecutedParams(executedParams);
        update.setErrorMessage(truncate(firstNonBlank(reason, "操作执行失败"), ERROR_MESSAGE_MAX));
        update.setExecutedAt(LocalDateTime.now());
        actionMapper.updateById(update);
        action.setStatus(AgentPendingAction.STATUS_FAILED);
        action.setErrorMessage(update.getErrorMessage());
        metrics.recordActionTransition(action.getToolName(), AgentPendingAction.STATUS_FAILED);
    }

    private String statusText(String status) {
        return switch (status == null ? "" : status) {
            case AgentPendingAction.STATUS_EXECUTED -> "执行";
            case AgentPendingAction.STATUS_EXECUTING -> "在执行中";
            case AgentPendingAction.STATUS_FAILED -> "失败";
            case AgentPendingAction.STATUS_EXPIRED -> "过期";
            default -> status;
        };
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
