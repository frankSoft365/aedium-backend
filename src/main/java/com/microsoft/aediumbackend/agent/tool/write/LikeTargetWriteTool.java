package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.like.LikeActionRequest;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusRequest;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusResult;
import com.microsoft.aediumbackend.model.enums.LikeTargetType;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CommentService;
import com.microsoft.aediumbackend.service.UserLikeService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class LikeTargetWriteTool extends AbstractWriteTool {

    private final UserLikeService userLikeService;
    private final ArticleService articleService;
    private final CommentService commentService;

    public LikeTargetWriteTool(UserLikeService userLikeService,
                               ArticleService articleService,
                               CommentService commentService) {
        this.userLikeService = userLikeService;
        this.articleService = articleService;
        this.commentService = commentService;
    }

    @Override
    public String name() {
        return "like_target";
    }

    @Override
    public String description() {
        return "给文章或评论点赞（targetType 1=文章 2=评论）。只会生成待确认动作，用户在界面点击确认后才会真正执行。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "targetType", Map.of("type", "integer", "enum", List.of(1, 2), "description", "1=文章 2=评论"),
                        "targetId", Map.of("type", "integer", "description", "文章或评论 ID")
                ),
                "required", List.of("targetType", "targetId")
        );
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        int targetType = AgentToolArgs.optionalInt(arguments, "targetType", 0, 0, Integer.MAX_VALUE);
        if (targetType != LikeTargetType.ARTICLE.getCode() && targetType != LikeTargetType.COMMENT.getCode()) {
            throw new AgentToolException("targetType 只能是 1（文章）或 2（评论）");
        }
        Long targetId = AgentToolArgs.requirePositiveLong(arguments, "targetId");
        String summary;
        if (targetType == LikeTargetType.ARTICLE.getCode()) {
            ArticlePreview preview = WriteToolSupport.requireArticle(articleService, targetId);
            if (context.getUserId().equals(WriteToolSupport.articleAuthorId(preview))) {
                throw new AgentToolException("不能点赞自己的文章");
            }
            summary = "给文章《" + WriteToolSupport.truncate(preview.getTitle(), 60) + "》点赞";
        } else {
            if (commentService.getById(targetId) == null) {
                throw new AgentToolException("评论不存在或已删除");
            }
            summary = "给评论 #" + targetId + " 点赞";
        }
        if (isLiked(targetType, targetId)) {
            throw new AgentToolException("已经点过赞了，无需重复操作");
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("targetType", targetType);
        params.put("targetId", targetId);
        return new AgentActionDraft(params, summary, false);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Integer targetType = WriteToolSupport.paramInt(params, "targetType");
        Long targetId = WriteToolSupport.paramLong(params, "targetId");
        userLikeService.handleAction(new LikeActionRequest(targetType, targetId, 1));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "like");
        result.put("targetType", targetType);
        result.put("targetId", targetId);
        return result;
    }

    private boolean isLiked(int targetType, Long targetId) {
        LikeBatchStatusResult status = userLikeService.batchStatus(
                new LikeBatchStatusRequest(targetType, List.of(targetId)));
        return status != null && status.getLikedMap() != null
                && Boolean.TRUE.equals(status.getLikedMap().get(String.valueOf(targetId)));
    }
}
