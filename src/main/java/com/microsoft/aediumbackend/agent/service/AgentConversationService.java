package com.microsoft.aediumbackend.agent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.aediumbackend.agent.dto.AgentCitation;
import com.microsoft.aediumbackend.agent.dto.AgentUserRef;
import com.microsoft.aediumbackend.agent.dto.AgentConversationPageVO;
import com.microsoft.aediumbackend.agent.dto.AgentConversationVO;
import com.microsoft.aediumbackend.agent.dto.AgentMessageVO;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.entity.AgentConversation;
import com.microsoft.aediumbackend.agent.entity.AgentMessage;
import com.microsoft.aediumbackend.agent.entity.AgentPendingAction;
import com.microsoft.aediumbackend.agent.llm.LlmMessage;
import com.microsoft.aediumbackend.agent.mapper.AgentConversationMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentMessageMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentPendingActionMapper;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AgentConversationService {

    public static final String ROLE_USER = "USER";
    public static final String ROLE_ASSISTANT = "ASSISTANT";
    public static final String DEFAULT_TITLE = "新对话";

    private final AgentConversationMapper conversationMapper;
    private final AgentMessageMapper messageMapper;
    private final AgentUserMapper agentUserMapper;
    private final AgentPendingActionMapper actionMapper;
    private final ObjectMapper objectMapper;

    public AgentConversationService(AgentConversationMapper conversationMapper,
                                    AgentMessageMapper messageMapper,
                                    AgentUserMapper agentUserMapper,
                                    AgentPendingActionMapper actionMapper,
                                    ObjectMapper objectMapper) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.agentUserMapper = agentUserMapper;
        this.actionMapper = actionMapper;
        this.objectMapper = objectMapper;
    }

    public AgentConversationVO createConversation(Long userId, String title) {
        AgentConversation conversation = createEntity(userId, title);
        return toVO(conversation);
    }

    public AgentConversation createEntity(Long userId, String title) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(ErrorCode.NO_AUTH, "请先登录");
        }
        String normalized = normalizeTitle(title);
        AgentConversation conversation = new AgentConversation();
        conversation.setUserId(userId);
        conversation.setTitle(StringUtils.hasText(normalized) ? normalized : DEFAULT_TITLE);
        conversation.setIsDelete(0);
        conversationMapper.insert(conversation);
        return conversation;
    }

    public AgentConversationPageVO listConversations(Long userId, String cursor, Integer size) {
        int pageSize = size == null ? 12 : size;
        if (pageSize < 1 || pageSize > 50) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "size 需在 1 到 50 之间");
        }
        AgentCursorCodec.Cursor decoded;
        try {
            decoded = AgentCursorCodec.decode(cursor);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, e.getMessage());
        }

        LambdaQueryWrapper<AgentConversation> query = new LambdaQueryWrapper<>();
        query.eq(AgentConversation::getUserId, userId)
                .eq(AgentConversation::getIsDelete, 0);
        if (decoded != null) {
            LocalDateTime cursorTime = decoded.time();
            Long cursorId = decoded.id();
            query.and(wrapper -> wrapper
                    .lt(AgentConversation::getUpdateTime, cursorTime)
                    .or(nested -> nested
                            .eq(AgentConversation::getUpdateTime, cursorTime)
                            .lt(AgentConversation::getId, cursorId)));
        }
        query.orderByDesc(AgentConversation::getUpdateTime)
                .orderByDesc(AgentConversation::getId)
                .last("LIMIT " + (pageSize + 1));

        List<AgentConversation> rows = conversationMapper.selectList(query);
        boolean hasMore = rows.size() > pageSize;
        List<AgentConversation> pageRows = hasMore ? rows.subList(0, pageSize) : rows;
        String nextCursor = null;
        if (hasMore && !pageRows.isEmpty()) {
            AgentConversation last = pageRows.get(pageRows.size() - 1);
            nextCursor = AgentCursorCodec.encode(last.getUpdateTime(), last.getId());
        }
        List<AgentConversationVO> items = pageRows.stream().map(this::toVO).toList();
        return new AgentConversationPageVO(items, hasMore, nextCursor);
    }

    public List<AgentMessageVO> listMessages(Long userId, Long conversationId) {
        requireOwned(conversationId, userId);
        List<AgentMessage> messages = messageMapper.selectList(
                new LambdaQueryWrapper<AgentMessage>()
                        .eq(AgentMessage::getConversationId, conversationId)
                        .orderByAsc(AgentMessage::getId)
        );
        List<AgentMessageVO> result = new ArrayList<>(messages.size());
        for (AgentMessage message : messages) {
            result.add(toMessageVO(message));
        }
        return result;
    }

    public void deleteConversation(Long userId, Long conversationId) {
        requireOwned(conversationId, userId);
        LambdaUpdateWrapper<AgentConversation> update = new LambdaUpdateWrapper<>();
        update.eq(AgentConversation::getId, conversationId)
                .eq(AgentConversation::getUserId, userId)
                .eq(AgentConversation::getIsDelete, 0)
                .set(AgentConversation::getIsDelete, 1)
                .set(AgentConversation::getUpdateTime, LocalDateTime.now());
        int rows = conversationMapper.update(null, update);
        if (rows == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        }
    }

    public AgentConversation resolveForChat(Long userId, Long conversationId) {
        if (conversationId == null) {
            return createEntity(userId, null);
        }
        return requireOwned(conversationId, userId);
    }

    public AgentConversation requireOwned(Long conversationId, Long userId) {
        if (conversationId == null || conversationId <= 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        }
        AgentConversation conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || Integer.valueOf(1).equals(conversation.getIsDelete())) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        }
        if (!conversation.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.NO_AUTH, "无权限访问该会话");
        }
        return conversation;
    }

    public List<LlmMessage> loadRecentHistory(Long conversationId, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        List<AgentMessage> rows = messageMapper.selectList(
                new LambdaQueryWrapper<AgentMessage>()
                        .eq(AgentMessage::getConversationId, conversationId)
                        .in(AgentMessage::getRole, List.of(ROLE_USER, ROLE_ASSISTANT))
                        .orderByDesc(AgentMessage::getId)
                        .last("LIMIT " + limit)
        );
        Collections.reverse(rows);
        Map<Long, List<AgentPendingAction>> actionsByMessage = loadActionsByMessage(rows);
        List<LlmMessage> history = new ArrayList<>();
        for (AgentMessage row : rows) {
            if (row.getContent() == null || row.getContent().isBlank()) {
                continue;
            }
            if (ROLE_USER.equals(row.getRole())) {
                history.add(LlmMessage.user(row.getContent()));
            } else if (ROLE_ASSISTANT.equals(row.getRole())) {
                String content = row.getContent();
                List<AgentCitation> citations = parseCitations(row.getExtra());
                if (!citations.isEmpty()) {
                    content += citationNote(citations);
                }
                List<AgentUserRef> userRefs = parseUserRefs(row.getExtra());
                if (!userRefs.isEmpty()) {
                    content += userNote(userRefs);
                }
                List<AgentPendingAction> actions = actionsByMessage.get(row.getId());
                if (actions != null && !actions.isEmpty()) {
                    content += actionOutcomeNote(actions);
                }
                history.add(LlmMessage.assistant(content));
            }
        }
        return history;
    }

    private Map<Long, List<AgentPendingAction>> loadActionsByMessage(List<AgentMessage> rows) {
        List<Long> assistantIds = rows.stream()
                .filter(row -> ROLE_ASSISTANT.equals(row.getRole()) && row.getId() != null)
                .map(AgentMessage::getId)
                .toList();
        if (assistantIds.isEmpty()) {
            return Map.of();
        }
        List<AgentPendingAction> actions = actionMapper.selectList(
                new LambdaQueryWrapper<AgentPendingAction>()
                        .in(AgentPendingAction::getMessageId, assistantIds)
                        .orderByAsc(AgentPendingAction::getId)
        );
        Map<Long, List<AgentPendingAction>> grouped = new LinkedHashMap<>();
        if (actions != null) {
            for (AgentPendingAction action : actions) {
                grouped.computeIfAbsent(action.getMessageId(), key -> new ArrayList<>()).add(action);
            }
        }
        return grouped;
    }

    private String actionOutcomeNote(List<AgentPendingAction> actions) {
        StringBuilder note = new StringBuilder("\n[系统注记] 该轮提案后续结局：");
        for (int i = 0; i < actions.size(); i++) {
            AgentPendingAction action = actions.get(i);
            if (i > 0) {
                note.append("；");
            }
            note.append("#").append(action.getId()).append(" ").append(action.getToolName())
                    .append("=").append(actionStatusText(action.getStatus()));
        }
        note.append("。以上为历史结局，本轮如需新操作必须重新调用写工具。");
        return note.toString();
    }

    private String citationNote(List<AgentCitation> citations) {
        StringBuilder note = new StringBuilder("\n[系统注记] 该轮引用文章（后续轮次可直接使用这些 articleId）：");
        boolean first = true;
        for (AgentCitation citation : citations) {
            if (citation.getArticleId() == null) {
                continue;
            }
            if (!first) {
                note.append("；");
            }
            first = false;
            note.append("articleId=").append(citation.getArticleId())
                    .append("《").append(citation.getTitle() == null ? "" : citation.getTitle()).append("》");
        }
        note.append("。");
        return note.toString();
    }

    private List<AgentCitation> parseCitations(Map<String, Object> extra) {
        if (extra == null || extra.get("citations") == null) {
            return List.of();
        }
        try {
            List<AgentCitation> parsed = objectMapper.convertValue(
                    extra.get("citations"),
                    new TypeReference<List<AgentCitation>>() {
                    }
            );
            return parsed == null ? List.of() : parsed;
        } catch (IllegalArgumentException ignored) {
            return List.of();
        }
    }

    private List<AgentUserRef> parseUserRefs(Map<String, Object> extra) {
        if (extra == null || extra.get("userRefs") == null) {
            return List.of();
        }
        try {
            List<AgentUserRef> parsed = objectMapper.convertValue(
                    extra.get("userRefs"),
                    new TypeReference<List<AgentUserRef>>() {
                    }
            );
            return parsed == null ? List.of() : parsed;
        } catch (IllegalArgumentException ignored) {
            return List.of();
        }
    }

    private String userNote(List<AgentUserRef> userRefs) {
        StringBuilder note = new StringBuilder("\n[系统注记] 该轮涉及用户（后续轮次可直接使用这些 userId）：");
        boolean first = true;
        for (AgentUserRef ref : userRefs) {
            if (ref.getUserId() == null) {
                continue;
            }
            if (!first) {
                note.append("；");
            }
            first = false;
            note.append("userId=").append(ref.getUserId())
                    .append(" ").append(ref.getUsername() == null ? "" : ref.getUsername());
        }
        note.append("。");
        return note.toString();
    }

    private String actionStatusText(String status) {
        return switch (status == null ? "" : status) {
            case AgentPendingAction.STATUS_PENDING -> "待用户确认";
            case AgentPendingAction.STATUS_EXECUTING -> "执行中";
            case AgentPendingAction.STATUS_EXECUTED -> "已确认执行";
            case AgentPendingAction.STATUS_FAILED -> "执行失败";
            case AgentPendingAction.STATUS_CANCELLED -> "用户已取消";
            case AgentPendingAction.STATUS_EXPIRED -> "已过期失效";
            default -> status;
        };
    }

    public String getUsername(Long userId) {
        AgentUserProfileRow row = agentUserMapper.findPublicProfile(userId);
        if (row != null && StringUtils.hasText(row.getUsername())) {
            return row.getUsername();
        }
        return "用户" + userId;
    }

    @Transactional(rollbackFor = Exception.class)
    public PreparedTurn prepareTurn(AgentConversation conversation, String message) {
        if (message == null || message.isBlank() || message.length() > 2000) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "消息长度需在1到2000字之间");
        }
        Long previousUserMessageCount = messageMapper.selectCount(
                new LambdaQueryWrapper<AgentMessage>()
                        .eq(AgentMessage::getConversationId, conversation.getId())
                        .eq(AgentMessage::getRole, ROLE_USER)
        );
        LocalDateTime now = LocalDateTime.now();

        AgentMessage userMessage = new AgentMessage();
        userMessage.setConversationId(conversation.getId());
        userMessage.setRole(ROLE_USER);
        userMessage.setContent(message);
        messageMapper.insert(userMessage);

        AgentMessage assistantMessage = new AgentMessage();
        assistantMessage.setConversationId(conversation.getId());
        assistantMessage.setRole(ROLE_ASSISTANT);
        assistantMessage.setContent("");
        messageMapper.insert(assistantMessage);

        String newTitle = null;
        if ((previousUserMessageCount == null || previousUserMessageCount == 0)
                && isDefaultTitle(conversation.getTitle())) {
            newTitle = deriveTitle(message);
        }

        LambdaUpdateWrapper<AgentConversation> update = new LambdaUpdateWrapper<>();
        update.eq(AgentConversation::getId, conversation.getId())
                .eq(AgentConversation::getIsDelete, 0)
                .set(AgentConversation::getUpdateTime, now);
        if (newTitle != null) {
            update.set(AgentConversation::getTitle, newTitle);
            conversation.setTitle(newTitle);
        }
        conversation.setUpdateTime(now);
        conversationMapper.update(null, update);
        return new PreparedTurn(userMessage, assistantMessage);
    }

    public void updateAssistantMessage(Long messageId, String content, Map<String, Object> extra) {
        AgentMessage update = new AgentMessage();
        update.setId(messageId);
        update.setContent(content == null ? "" : content);
        update.setExtra(extra);
        messageMapper.updateById(update);
    }

    public void failTurn(Long assistantMessageId, String content, String finishReason) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("finishReason", finishReason);
        extra.put("citations", List.of());
        updateAssistantMessage(assistantMessageId, content, extra);
    }

    private String normalizeTitle(String title) {
        if (title == null) {
            return null;
        }
        String trimmed = title.trim();
        if (trimmed.length() > 100) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "会话标题最多100字");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    private boolean isDefaultTitle(String title) {
        return !StringUtils.hasText(title) || DEFAULT_TITLE.equals(title);
    }

    private String deriveTitle(String message) {
        String normalized = message.trim().replaceAll("\\s+", " ");
        if (normalized.isEmpty()) {
            return DEFAULT_TITLE;
        }
        int codePoints = normalized.codePointCount(0, normalized.length());
        if (codePoints <= 30) {
            return normalized;
        }
        int end = normalized.offsetByCodePoints(0, 30);
        return normalized.substring(0, end);
    }

    private AgentConversationVO toVO(AgentConversation conversation) {
        return new AgentConversationVO(
                conversation.getId(),
                conversation.getTitle(),
                conversation.getCreateTime(),
                conversation.getUpdateTime()
        );
    }

    private AgentMessageVO toMessageVO(AgentMessage message) {
        List<AgentCitation> citations = parseCitations(message.getExtra());
        return new AgentMessageVO(
                message.getId(),
                message.getConversationId(),
                message.getRole(),
                message.getContent(),
                citations,
                List.of(),
                message.getCreateTime()
        );
    }

    public record PreparedTurn(AgentMessage userMessage, AgentMessage assistantMessage) {
    }
}
