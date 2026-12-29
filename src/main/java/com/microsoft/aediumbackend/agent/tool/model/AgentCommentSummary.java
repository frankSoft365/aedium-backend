package com.microsoft.aediumbackend.agent.tool.model;

public record AgentCommentSummary(
        Long commentId,
        Long articleId,
        Long parentId,
        Long authorId,
        String authorName,
        String content,
        Integer likeCount,
        Integer replyCount,
        String createdAt,
        Long replyToUserId,
        String replyToUsername
) {
}
