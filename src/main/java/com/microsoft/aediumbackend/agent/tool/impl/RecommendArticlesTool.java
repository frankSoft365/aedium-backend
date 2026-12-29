package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolSupport;
import com.microsoft.aediumbackend.model.dto.activity.request.UserActivitiesQuery;
import com.microsoft.aediumbackend.model.dto.activity.response.Post;
import com.microsoft.aediumbackend.model.dto.activity.response.UserActivity;
import com.microsoft.aediumbackend.model.dto.article.request.HomeArticleListRequest;
import com.microsoft.aediumbackend.model.dto.article.request.UserArticleListRequest;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.readingHistory.request.ReadingHistoryQuery;
import com.microsoft.aediumbackend.model.enums.ActivityType;
import com.microsoft.aediumbackend.model.vo.UserVO;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.UserFollowService;
import com.microsoft.aediumbackend.service.activity.ActivityService;
import com.microsoft.aediumbackend.service.readingHistory.ReadingHistoryService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class RecommendArticlesTool implements AgentTool {

    private static final int MAX_CANDIDATES = 15;
    private static final int MAX_FOLLOWING_AUTHORS = 5;
    private static final int ARTICLES_PER_AUTHOR = 5;

    private final ReadingHistoryService readingHistoryService;
    private final ActivityService activityService;
    private final UserFollowService userFollowService;
    private final ArticleService articleService;

    public RecommendArticlesTool(ReadingHistoryService readingHistoryService,
                                 ActivityService activityService,
                                 UserFollowService userFollowService,
                                 ArticleService articleService) {
        this.readingHistoryService = readingHistoryService;
        this.activityService = activityService;
        this.userFollowService = userFollowService;
        this.articleService = articleService;
    }

    @Override
    public String name() {
        return "recommend_articles";
    }

    @Override
    public String description() {
        return "为当前用户生成文章推荐候选：基于最近阅读、点赞记录与关注作者的最新文章，过滤已读/已赞/自己的文章后返回最多15篇候选元数据，由你排序并给出3~5篇推荐理由。无需入参。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of("type", "object", "properties", Map.of());
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long userId = context.getUserId();
        Set<Long> excluded = new LinkedHashSet<>();
        collectReadArticleIds(userId, excluded);
        collectLikedArticleIds(userId, excluded);

        Map<Long, Candidate> candidates = new LinkedHashMap<>();
        collectFollowingAuthorArticles(userId, candidates);
        collectHomeArticles(candidates);

        List<Map<String, Object>> items = new ArrayList<>();
        for (Candidate candidate : candidates.values()) {
            if (items.size() >= MAX_CANDIDATES) {
                break;
            }
            ArticlePreview preview = candidate.preview();
            Long authorId = preview.getCreator() == null ? null : preview.getCreator().getId();
            if (excluded.contains(preview.getId()) || userId.equals(authorId)) {
                continue;
            }
            context.addArticleCitation(preview);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("source", candidate.source());
            item.put("article", AgentToolSupport.toArticleSummary(preview));
            items.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("note", "候选已排除用户读过、点过赞和自己发布的文章；请结合用户问题排序，推荐3~5篇并说明理由，引用必须来自以上候选。");
        return result;
    }

    private void collectReadArticleIds(Long userId, Set<Long> excluded) {
        ReadingHistoryQuery query = new ReadingHistoryQuery();
        query.setSize(20);
        CursorPage<ArticlePreview> page = readingHistoryService.getReadingHistoryList(userId, query);
        if (page != null && page.getItems() != null) {
            for (ArticlePreview preview : page.getItems()) {
                if (preview != null && preview.getId() != null) {
                    excluded.add(preview.getId());
                }
            }
        }
    }

    private void collectLikedArticleIds(Long userId, Set<Long> excluded) {
        UserActivitiesQuery query = new UserActivitiesQuery();
        query.setUserId(userId);
        query.setActivityTypes(List.of(ActivityType.POST_CLAPPED.getValue()));
        query.setSize(20);
        CursorPage<UserActivity> page = activityService.getUserActivityList(query);
        if (page != null && page.getItems() != null) {
            for (UserActivity activity : page.getItems()) {
                Post post = activity == null ? null : activity.getPost();
                if (post != null && post.getId() != null) {
                    excluded.add(post.getId());
                }
            }
        }
    }

    private void collectFollowingAuthorArticles(Long userId, Map<Long, Candidate> candidates) {
        CursorPage<UserVO> following = userFollowService.getFollowing(userId, AgentCursorCodec.toRequest(null, 10));
        if (following == null || following.getItems() == null) {
            return;
        }
        int authors = 0;
        for (UserVO user : following.getItems()) {
            if (authors >= MAX_FOLLOWING_AUTHORS || user == null || user.getId() == null || userId.equals(user.getId())) {
                continue;
            }
            authors++;
            UserArticleListRequest request = new UserArticleListRequest();
            request.setUserId(user.getId());
            request.setSize(ARTICLES_PER_AUTHOR);
            CursorPage<ArticlePreview> page = articleService.getUserArticleList(request);
            addCandidates(page, "following_author", candidates);
        }
    }

    private void collectHomeArticles(Map<Long, Candidate> candidates) {
        HomeArticleListRequest request = new HomeArticleListRequest();
        request.setSize(MAX_CANDIDATES);
        CursorPage<ArticlePreview> page = articleService.getPublicHomeArticleList(request);
        addCandidates(page, "home_feed", candidates);
    }

    private void addCandidates(CursorPage<ArticlePreview> page, String source, Map<Long, Candidate> candidates) {
        if (page == null || page.getItems() == null) {
            return;
        }
        for (ArticlePreview preview : page.getItems()) {
            if (preview == null || preview.getId() == null
                    || preview.getTitle() == null || preview.getTitle().isBlank()) {
                continue;
            }
            candidates.putIfAbsent(preview.getId(), new Candidate(preview, source));
        }
    }

    private record Candidate(ArticlePreview preview, String source) {
    }
}
