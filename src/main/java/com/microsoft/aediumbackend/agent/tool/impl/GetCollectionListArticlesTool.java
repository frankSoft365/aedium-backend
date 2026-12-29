package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolSupport;
import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.service.CollectionListService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetCollectionListArticlesTool implements AgentTool {

    private static final int MAX_ITEMS = 20;

    private final CollectionListService collectionListService;

    public GetCollectionListArticlesTool(CollectionListService collectionListService) {
        this.collectionListService = collectionListService;
    }

    @Override
    public String name() {
        return "get_collection_list_articles";
    }

    @Override
    public String description() {
        return "获取指定收藏夹中的文章摘要列表（仅本人收藏夹或公开收藏夹可访问），最多返回20篇。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "listId", Map.of("type", "integer", "description", "收藏夹 ID")
                ),
                "required", List.of("listId")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long listId = AgentToolArgs.requirePositiveLong(arguments, "listId");
        List<ArticlePreview> previews = collectionListService.getListArticles(listId);

        List<ArticlePreview> activePreviews = new ArrayList<>();
        if (previews != null) {
            for (ArticlePreview preview : previews) {
                if (preview != null && preview.getTitle() != null && !preview.getTitle().isBlank()) {
                    activePreviews.add(preview);
                }
            }
        }

        boolean truncated = activePreviews.size() > MAX_ITEMS;
        List<ArticlePreview> limited = truncated ? activePreviews.subList(0, MAX_ITEMS) : activePreviews;
        List<AgentArticleSummary> items = new ArrayList<>();
        for (ArticlePreview preview : limited) {
            context.addArticleCitation(preview);
            items.add(AgentToolSupport.toArticleSummary(preview));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("listId", listId);
        result.put("items", items);
        result.put("total", activePreviews.size());
        result.put("truncated", truncated);
        return result;
    }
}
