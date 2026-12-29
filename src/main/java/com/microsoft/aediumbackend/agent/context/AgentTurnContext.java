package com.microsoft.aediumbackend.agent.context;

import com.microsoft.aediumbackend.agent.dto.AgentCitation;
import com.microsoft.aediumbackend.agent.dto.AgentUserRef;
import com.microsoft.aediumbackend.agent.tool.AgentTime;
import com.microsoft.aediumbackend.model.dto.article.response.ArticleDetail;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AgentTurnContext {

    private final Long userId;
    private final Long conversationId;
    private final String turnId;
    private final Map<Long, AgentCitation> citations = new LinkedHashMap<>();
    private final Map<Long, AgentUserRef> userRefs = new LinkedHashMap<>();
    private Long assistantMessageId;

    public AgentTurnContext(Long userId, Long conversationId, String turnId) {
        this.userId = userId;
        this.conversationId = conversationId;
        this.turnId = turnId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getConversationId() {
        return conversationId;
    }

    public String getTurnId() {
        return turnId;
    }

    public Long getAssistantMessageId() {
        return assistantMessageId;
    }

    public void setAssistantMessageId(Long assistantMessageId) {
        this.assistantMessageId = assistantMessageId;
    }

    public void addArticleCitation(ArticlePreview preview) {
        if (preview == null) {
            return;
        }
        String authorName = preview.getCreator() == null ? null : preview.getCreator().getUsername();
        addArticleCitation(preview.getId(), preview.getTitle(), authorName, preview.getPublishAt());
    }

    public void addArticleCitation(ArticleDetail detail) {
        if (detail == null) {
            return;
        }
        String authorName = detail.getCreator() == null ? null : detail.getCreator().getUsername();
        addArticleCitation(detail.getId(), detail.getTitle(), authorName, detail.getPublishAt());
    }

    public void addArticleCitation(Long articleId, String title, String authorName, LocalDateTime publishAt) {
        if (articleId == null || title == null || title.isBlank()) {
            return;
        }
        citations.putIfAbsent(articleId, new AgentCitation(
                articleId,
                title,
                authorName,
                AgentTime.format(publishAt)
        ));
    }

    public List<AgentCitation> getCitations() {
        return new ArrayList<>(citations.values());
    }

    public void addUserRef(Long userId, String username) {
        if (userId == null) {
            return;
        }
        userRefs.putIfAbsent(userId, new AgentUserRef(userId, username));
    }

    public List<AgentUserRef> getUserRefs() {
        return new ArrayList<>(userRefs.values());
    }
}
