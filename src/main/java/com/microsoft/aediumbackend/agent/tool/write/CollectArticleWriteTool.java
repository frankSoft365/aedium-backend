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
public class CollectArticleWriteTool extends AbstractWriteTool {

    private final CollectionListService collectionListService;
    private final ArticleService articleService;

    public CollectArticleWriteTool(CollectionListService collectionListService, ArticleService articleService) {
        this.collectionListService = collectionListService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "collect_article";
    }

    @Override
    public String description() {
        return "把文章收藏到指定收藏夹（listId 不传则收藏到默认收藏夹）。只会生成待确认动作，用户确认后才执行。"
                + "listId 必须是用户本人的收藏夹，可先用 get_my_collection_lists 查询。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleId", Map.of("type", "integer", "description", "文章 ID"),
                        "listId", Map.of("type", "integer", "description", "收藏夹 ID，不传则用默认收藏夹")
                ),
                "required", List.of("articleId")
        );
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        Long articleId = AgentToolArgs.requirePositiveLong(arguments, "articleId");
        Long listId = AgentToolArgs.optionalPositiveLong(arguments, "listId");
        ArticlePreview preview = WriteToolSupport.requireArticle(articleService, articleId);

        List<ArticleCollectStatusVO> lists = collectionListService.getArticleCollectStatus(articleId);
        if (lists == null) {
            lists = List.of();
        }
        ArticleCollectStatusVO target;
        if (listId != null) {
            target = lists.stream().filter(l -> listId.equals(l.getListId())).findFirst()
                    .orElseThrow(() -> new AgentToolException("收藏夹不存在或不属于当前用户"));
        } else {
            target = lists.stream().filter(l -> Integer.valueOf(1).equals(l.getIsDefault())).findFirst().orElse(null);
        }
        if (target != null && Boolean.TRUE.equals(target.getIsCollected())) {
            throw new AgentToolException("该文章已在收藏夹「" + target.getListName() + "」中");
        }
        String listName = target == null ? "默认收藏夹" : target.getListName();

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("articleId", articleId);
        if (listId != null) {
            params.put("listId", listId);
        }
        String summary = "收藏文章《" + WriteToolSupport.truncate(preview.getTitle(), 60) + "》到「" + listName + "」";
        return new AgentActionDraft(params, summary, false);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Long articleId = WriteToolSupport.paramLong(params, "articleId");
        Long listId = WriteToolSupport.optionalParamLong(params, "listId");
        collectionListService.addArticleToList(articleId, listId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "collect");
        result.put("articleId", articleId);
        result.put("listId", listId);
        return result;
    }
}
