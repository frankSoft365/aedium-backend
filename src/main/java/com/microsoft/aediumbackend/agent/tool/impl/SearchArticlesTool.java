package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.tool.AgentToolSupport;
import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.search.ArticleSearchService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class SearchArticlesTool implements AgentTool {

    private final ArticleSearchService articleSearchService;
    private final ArticleService articleService;

    public SearchArticlesTool(ArticleSearchService articleSearchService, ArticleService articleService) {
        this.articleSearchService = articleSearchService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "search_articles";
    }

    @Override
    public String description() {
        return "按关键词搜索社区文章，返回文章摘要列表（articleId、标题、副标题、作者、发布时间、点赞数、评论数），结果已按相关性排序。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "keyword", Map.of("type", "string", "description", "搜索关键词"),
                        "limit", Map.of("type", "integer", "minimum", 1, "maximum", 5, "description", "最多返回条数，默认5，最大5")
                ),
                "required", List.of("keyword")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        String keyword = AgentToolArgs.requireNonBlankString(arguments, "keyword");
        if (keyword.length() > 100) {
            throw new IllegalArgumentException("参数 keyword 过长");
        }
        int limit = AgentToolArgs.optionalInt(arguments, "limit", 5, 1, 5);

        List<Long> articleIds;
        try {
            articleIds = articleSearchService.searchArticleIds(keyword, limit);
        } catch (Exception e) {
            throw new AgentToolException("搜索服务暂时不可用");
        }
        if (articleIds == null) {
            articleIds = List.of();
        }

        Map<Long, ArticlePreview> previewMap = articleService.getArticlePreviewByIds(articleIds, true);
        List<AgentArticleSummary> items = new ArrayList<>();
        if (articleIds != null) {
            for (Long articleId : articleIds) {
                ArticlePreview preview = previewMap.get(articleId);
                if (preview == null || preview.getTitle() == null || preview.getTitle().isBlank()) {
                    continue;
                }
                context.addArticleCitation(preview);
                items.add(AgentToolSupport.toArticleSummary(preview));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("keyword", keyword);
        result.put("items", items);
        result.put("total", items.size());
        if (items.isEmpty()) {
            result.put("message", "未找到相关文章");
        }
        return result;
    }
}
