package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.tool.AgentToolSupport;
import com.microsoft.aediumbackend.agent.tool.model.AgentCommentSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.comment.response.CommentThreadDTO;
import com.microsoft.aediumbackend.model.dto.comment.response.CommentView;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CommentService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetArticleCommentsTool implements AgentTool {

    private final ArticleService articleService;
    private final CommentService commentService;

    public GetArticleCommentsTool(ArticleService articleService, CommentService commentService) {
        this.articleService = articleService;
        this.commentService = commentService;
    }

    @Override
    public String name() {
        return "get_article_comments";
    }

    @Override
    public String description() {
        return "获取指定文章的一级评论列表（按时间倒序），支持 cursor 游标翻页，返回评论内容、作者、点赞数与回复数。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "文章 ID"),
                        "cursor", Map.of("type", "string", "description", "上一页返回的 nextCursor，不传表示第一页"),
                        "size", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "返回条数，默认10，最大20")
                ),
                "required", List.of("articleId")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");
        String cursor = AgentToolArgs.optionalString(arguments, "cursor");
        int size = AgentToolArgs.optionalInt(arguments, "size", 10, 1, 20);

        Map<Long, ArticlePreview> previewMap = articleService.getArticlePreviewByIds(List.of(articleId), true);
        ArticlePreview preview = previewMap.get(articleId);
        if (preview == null || preview.getTitle() == null || preview.getTitle().isBlank()) {
            throw new AgentToolException("文章不存在或已删除");
        }
        context.addArticleCitation(preview);

        CursorPageRequest request = AgentCursorCodec.toRequest(cursor, size);
        CursorPage<CommentThreadDTO> page = commentService.getRootComments(articleId, request);

        List<AgentCommentSummary> items = new ArrayList<>();
        if (page.getItems() != null) {
            for (CommentThreadDTO thread : page.getItems()) {
                if (thread == null || thread.getRoot() == null) {
                    continue;
                }
                CommentView root = thread.getRoot();
                if (root.getContent() == null || root.getContent().isBlank()) {
                    continue;
                }
                items.add(AgentToolSupport.toCommentSummary(articleId, root, thread.getTotalReplyCount()));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("articleId", articleId);
        result.put("items", items);
        result.put("hasMore", page.isHasMore());
        result.put("nextCursor", page.isHasMore()
                ? AgentCursorCodec.encode(page.getNextCursorCreatedAt(), page.getNextCursorId())
                : null);
        return result;
    }
}
