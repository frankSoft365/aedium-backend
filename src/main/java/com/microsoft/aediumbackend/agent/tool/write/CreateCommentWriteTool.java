package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.comment.request.CreateCommentRequest;
import com.microsoft.aediumbackend.model.entity.Comment;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CommentService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class CreateCommentWriteTool extends AbstractWriteTool {

    private final CommentService commentService;
    private final ArticleService articleService;

    public CreateCommentWriteTool(CommentService commentService, ArticleService articleService) {
        this.commentService = commentService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "create_comment";
    }

    @Override
    public String description() {
        return "发表评论或回复某条评论（parentId 为被回复的一级评论 ID，可选）。只会生成待确认动作，"
                + "用户可以在确认前编辑评论内容，确认后才发布。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "文章 ID"),
                        "content", Map.of("type", "string", "maxLength", 2000, "description", "评论内容，1~2000 字"),
                        "parentId", Map.of("type", "integer", "description", "回复的一级评论 ID，可选")
                ),
                "required", List.of("articleId", "content")
        );
    }

    @Override
    public boolean editable() {
        return true;
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");
        String content = AgentToolArgs.requireNonBlankString(arguments, "content");
        Long parentId = AgentToolArgs.optionalPositiveLong(arguments, "parentId");
        if (content.length() > 2000) {
            throw new AgentToolException("评论内容不能超过2000字");
        }
        ArticlePreview preview = WriteToolSupport.requireArticle(articleService, articleId);
        if (parentId != null) {
            Comment parent = commentService.getById(parentId);
            if (parent == null || !articleId.equals(parent.getArticleId())) {
                throw new AgentToolException("要回复的评论不存在或不属于该文章");
            }
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("articleId", articleId);
        params.put("content", content);
        if (parentId != null) {
            params.put("parentId", parentId);
        }
        String action = parentId == null ? "评论" : "回复评论 #" + parentId;
        String summary = "在文章《" + WriteToolSupport.truncate(preview.getTitle(), 40) + "》下" + action
                + "：" + WriteToolSupport.truncate(content, 80);
        return new AgentActionDraft(params, summary, true);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Long articleId = WriteToolSupport.paramLong(params, "articleId");
        String content = WriteToolSupport.paramString(params, "content");
        if (content.length() > 2000) {
            throw new AgentToolException("评论内容不能超过2000字");
        }
        Long parentId = WriteToolSupport.optionalParamLong(params, "parentId");
        commentService.addComment(articleId, userId, new CreateCommentRequest(content, parentId));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "create_comment");
        result.put("articleId", articleId);
        result.put("parentId", parentId);
        return result;
    }
}
