package com.microsoft.aediumbackend.agent.tool.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.tool.AgentToolSupport;
import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.dto.article.request.UserArticleListRequest;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.entity.Article;
import com.microsoft.aediumbackend.service.ArticleService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ListUserArticlesTool implements AgentTool {

    private final ArticleService articleService;
    private final AgentUserMapper agentUserMapper;

    public ListUserArticlesTool(ArticleService articleService, AgentUserMapper agentUserMapper) {
        this.articleService = articleService;
        this.agentUserMapper = agentUserMapper;
    }

    @Override
    public String name() {
        return "list_user_articles";
    }

    @Override
    public String description() {
        return "查询指定用户作为作者发布的文章列表（含置顶，按发布时间倒序）与发布总数，支持 cursor 游标翻页。total 为该用户已发布文章总数，items 为当前页摘要。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "userId", Map.of("type", "integer", "description", "作者的用户 ID"),
                        "cursor", Map.of("type", "string", "description", "上一页返回的 nextCursor，不传表示第一页"),
                        "size", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "返回条数，默认10，最大20")
                ),
                "required", List.of("userId")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long userId = AgentToolArgs.requirePositiveLong(arguments, "userId");
        AgentUserProfileRow user = agentUserMapper.findPublicProfile(userId);
        if (user == null) {
            throw new AgentToolException("用户不存在");
        }
        context.addUserRef(user.getId(), user.getUsername());

        String cursor = AgentToolArgs.optionalString(arguments, "cursor");
        int size = AgentToolArgs.optionalInt(arguments, "size", 10, 1, 20);
        CursorPageRequest cursorRequest = AgentCursorCodec.toRequest(cursor, size);

        UserArticleListRequest request = new UserArticleListRequest();
        request.setUserId(userId);
        request.setLastCreatedAt(cursorRequest.getLastCreatedAt());
        request.setLastId(cursorRequest.getLastId());
        request.setSize(size);

        CursorPage<ArticlePreview> page = articleService.getUserArticleList(request);
        long total = articleService.count(new LambdaQueryWrapper<Article>().eq(Article::getAuthorId, userId));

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
        result.put("userId", user.getId());
        result.put("username", user.getUsername());
        result.put("total", total);
        result.put("items", items);
        result.put("hasMore", page.isHasMore());
        result.put("nextCursor", page.isHasMore()
                ? AgentCursorCodec.encode(page.getNextCursorCreatedAt(), page.getNextCursorId())
                : null);
        return result;
    }
}