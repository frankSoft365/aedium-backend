package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.repost.response.RepostState;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.repost.RepostService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class DeleteRepostWriteTool extends AbstractWriteTool {

    private final RepostService repostService;
    private final ArticleService articleService;

    public DeleteRepostWriteTool(RepostService repostService, ArticleService articleService) {
        this.repostService = repostService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "delete_repost";
    }

    @Override
    public String description() {
        return "删除自己对某篇文章的转发（按文章 ID 定位本人的转发记录）。只会生成待确认动作，用户确认后才执行。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "已转发文章的 ID")
                ),
                "required", List.of("articleId")
        );
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");
        RepostState state = repostService.getRepostStateForUser(context.getUserId(), articleId);
        if (state == null || !Boolean.TRUE.equals(state.getHasReposted())) {
            throw new AgentToolException("没有找到你对这篇文章的转发记录");
        }
        ArticlePreview preview = WriteToolSupport.requireArticle(articleService, articleId);

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("articleId", articleId);
        String summary = "删除对文章《" + WriteToolSupport.truncate(preview.getTitle(), 60) + "》的转发";
        return new AgentActionDraft(params, summary, false);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Long articleId = WriteToolSupport.paramLong(params, "articleId");
        repostService.deleteRepost(userId, articleId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "delete_repost");
        result.put("articleId", articleId);
        return result;
    }
}
