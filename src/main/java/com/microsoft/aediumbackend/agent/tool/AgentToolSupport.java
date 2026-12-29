package com.microsoft.aediumbackend.agent.tool;

import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.agent.tool.model.AgentCommentSummary;
import com.microsoft.aediumbackend.model.dto.activity.response.PreviewContent;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.comment.response.CommentView;

public final class AgentToolSupport {

    private AgentToolSupport() {
    }

    public static AgentArticleSummary toArticleSummary(ArticlePreview preview) {
        String authorName = preview.getCreator() == null ? null : preview.getCreator().getUsername();
        Long authorId = preview.getCreator() == null ? null : preview.getCreator().getId();
        String subtitle = null;
        PreviewContent previewContent = preview.getExtendedPreviewContent();
        if (previewContent != null && !Boolean.TRUE.equals(previewContent.getIsFullContent())) {
            subtitle = previewContent.getSubtitle();
        }
        return new AgentArticleSummary(
                preview.getId(),
                preview.getTitle(),
                subtitle,
                authorId,
                authorName,
                AgentTime.format(preview.getPublishAt()),
                preview.getClapCount(),
                preview.getResponseCount()
        );
    }

    public static AgentCommentSummary toCommentSummary(Long articleId, CommentView view, Integer replyCount) {
        String content = view.getContent() == null ? "" : view.getContent();
        return new AgentCommentSummary(
                view.getId(),
                articleId,
                view.getParentId(),
                view.getUserId(),
                view.getUsername(),
                AgentTime.truncate(content, 800),
                view.getLikeCount(),
                replyCount,
                AgentTime.format(view.getCreatedAt()),
                view.getReplyToUserId(),
                view.getReplyToUsername()
        );
    }
}
