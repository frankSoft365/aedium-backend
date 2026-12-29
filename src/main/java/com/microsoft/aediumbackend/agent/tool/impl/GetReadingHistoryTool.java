package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolSupport;
import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.readingHistory.request.ReadingHistoryQuery;
import com.microsoft.aediumbackend.service.readingHistory.ReadingHistoryService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetReadingHistoryTool implements AgentTool {

    private final ReadingHistoryService readingHistoryService;

    public GetReadingHistoryTool(ReadingHistoryService readingHistoryService) {
        this.readingHistoryService = readingHistoryService;
    }

    @Override
    public String name() {
        return "get_reading_history";
    }

    @Override
    public String description() {
        return "查询当前用户自己的阅读历史（按阅读时间倒序），支持 cursor 游标翻页，返回文章摘要列表与下一页游标。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "cursor", Map.of("type", "string", "description", "上一页返回的 nextCursor，不传表示第一页"),
                        "size", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "返回条数，默认10，最大20")
                )
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        String cursor = AgentToolArgs.optionalString(arguments, "cursor");
        int size = AgentToolArgs.optionalInt(arguments, "size", 10, 1, 20);
        CursorPageRequest cursorRequest = AgentCursorCodec.toRequest(cursor, size);

        ReadingHistoryQuery query = new ReadingHistoryQuery();
        query.setLastCreatedAt(cursorRequest.getLastCreatedAt());
        query.setLastId(cursorRequest.getLastId());
        query.setSize(size);

        CursorPage<ArticlePreview> page = readingHistoryService.getReadingHistoryList(context.getUserId(), query);
        List<AgentArticleSummary> items = new ArrayList<>();
        if (page.getItems() != null) {
            for (ArticlePreview preview : page.getItems()) {
                if (preview == null || preview.getTitle() == null || preview.getTitle().isBlank()) {
                    continue;
                }
                context.addArticleCitation(preview);
                items.add(AgentToolSupport.toArticleSummary(preview));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("hasMore", page.isHasMore());
        result.put("nextCursor", page.isHasMore()
                ? AgentCursorCodec.encode(page.getNextCursorCreatedAt(), page.getNextCursorId())
                : null);
        return result;
    }
}
