package com.microsoft.aediumbackend.agent.tool.model;

public record AgentArticleSummary(
        Long articleId,
        String title,
        String subtitle,
        Long authorId,
        String authorName,
        String publishAt,
        Integer likeCount,
        Integer commentCount
) {
}
