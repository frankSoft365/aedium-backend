package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.vo.ArticleCollectStatusVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CollectionListService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class UncollectArticleWriteTool extends AbstractWriteTool {

    private final CollectionListService collectionListService;
    private final ArticleService articleService;

    public UncollectArticleWriteTool(CollectionListService collectionListService, ArticleService articleService) {
        this.collectionListService = collectionListService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "uncollect_article";
    }

    @Override
    public String description() {
        return "把文章从指定收藏夹取消收藏（listId 必填，必须属于当前用户）。只会生成待确认动作，用户确认后才执行。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "文章 ID"),
                        "listId", Map.of("type", "integer", "description", "收藏夹 ID")
                ),
                "required", List.of("articleId", "listId")
        );
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");
        Long listId = AgentToolArgs.requirePositiveLong(arguments, "listId");
        ArticlePreview preview = WriteToolSupport.requireArticle(articleService, articleId);

        List<ArticleCollectStatusVO> lists = collectionListService.getArticleCollectStatus(articleId);
        ArticleCollectStatusVO target = lists == null ? null : lists.stream()
                .filter(l -> listId.equals(l.getListId())).findFirst().orElse(null);
        if (target == null) {
            throw new AgentToolException("收藏夹不存在或不属于当前用户");
        }
        if (!Boolean.TRUE.equals(target.getIsCollected())) {
            throw new AgentToolException("该文章不在收藏夹「" + target.getListName() + "」中");
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("articleId", articleId);
        params.put("listId", listId);
        String summary = "从「" + target.getListName() + "」取消收藏《"
                + WriteToolSupport.truncate(preview.getTitle(), 60) + "》";
        return new AgentActionDraft(params, summary, false);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Long articleId = WriteToolSupport.paramLong(params, "articleId");
        Long listId = WriteToolSupport.paramLong(params, "listId");
        collectionListService.removeArticleFromList(listId, articleId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "uncollect");
        result.put("articleId", articleId);
        result.put("listId", listId);
        return result;
    }
}
