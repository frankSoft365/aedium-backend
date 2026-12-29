package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentCitation;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.model.dto.activity.response.Creator;
import com.microsoft.aediumbackend.model.dto.activity.response.Post;
import com.microsoft.aediumbackend.model.dto.activity.response.UserActivity;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.notification.response.NotificationCursorPage;
import com.microsoft.aediumbackend.model.dto.notification.response.NotificationVO;
import com.microsoft.aediumbackend.model.dto.notification.response.UnreadCountVO;
import com.microsoft.aediumbackend.model.dto.readingHistory.request.ReadingHistoryQuery;
import com.microsoft.aediumbackend.model.enums.NotificationQueryType;
import com.microsoft.aediumbackend.model.vo.UserVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.NotificationService;
import com.microsoft.aediumbackend.service.UserFollowService;
import com.microsoft.aediumbackend.service.activity.ActivityService;
import com.microsoft.aediumbackend.service.readingHistory.ReadingHistoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent M3 阅读历史/动态/通知/推荐工具测试")
class AgentRecommendToolsTest {

    @Mock
    private ReadingHistoryService readingHistoryService;
    @Mock
    private ActivityService activityService;
    @Mock
    private NotificationService notificationService;
    @Mock
    private UserFollowService userFollowService;
    @Mock
    private ArticleService articleService;

    private final AgentTurnContext context = new AgentTurnContext(1L, 2L, "turn-1");

    @Test
    @DisplayName("阅读历史返回摘要、游标与引用")
    @SuppressWarnings("unchecked")
    void readingHistory_mapsPageAndCitation() {
        GetReadingHistoryTool tool = new GetReadingHistoryTool(readingHistoryService);
        LocalDateTime next = LocalDateTime.of(2026, 12, 1, 10, 0, 0);
        CursorPage<ArticlePreview> page = new CursorPage<>();
        page.setItems(List.of(preview(11L, "读过的文章", 8L), preview(12L, " ", 8L)));
        page.setHasMore(true);
        page.setNextCursorCreatedAt(next);
        page.setNextCursorId(11L);
        when(readingHistoryService.getReadingHistoryList(eq(1L), any(ReadingHistoryQuery.class))).thenReturn(page);

        Map<String, Object> result = (Map<String, Object>) tool.execute(context, Map.of("size", 5));

        List<AgentArticleSummary> items = (List<AgentArticleSummary>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(11L, items.get(0).articleId());
        assertEquals("读过的文章", items.get(0).title());
        assertEquals(true, result.get("hasMore"));
        assertTrue(((String) result.get("nextCursor")).contains("2026-12-01T10:00"));
        assertTrue(citationIds(context).contains(11L));
        assertFalse(citationIds(context).contains(12L));
    }

    @Test
    @DisplayName("阅读历史无更多时 nextCursor 为空")
    @SuppressWarnings("unchecked")
    void readingHistory_lastPage() {
        GetReadingHistoryTool tool = new GetReadingHistoryTool(readingHistoryService);
        CursorPage<ArticlePreview> page = new CursorPage<>();
        page.setItems(List.of());
        page.setHasMore(false);
        when(readingHistoryService.getReadingHistoryList(eq(1L), any(ReadingHistoryQuery.class))).thenReturn(page);

        Map<String, Object> result = (Map<String, Object>) tool.execute(context, Map.of());

        assertNull(result.get("nextCursor"));
        assertEquals(false, result.get("hasMore"));
    }

    @Test
    @DisplayName("我的动态映射点赞与评论两类并校验类型入参")
    @SuppressWarnings("unchecked")
    void myActivities_mapsTypesAndValidates() {
        GetMyActivitiesTool tool = new GetMyActivitiesTool(activityService);
        UserActivity clap = new UserActivity();
        clap.setActivityId(100L);
        clap.setActivityType("POST_CLAPPED");
        clap.setOccurredAt(LocalDateTime.of(2026, 12, 20, 8, 30));
        Post likedPost = new Post();
        likedPost.setId(11L);
        likedPost.setTitle("被赞文章");
        likedPost.setCreator(new Creator(8L, null, "作者甲"));
        likedPost.setClapCount(7);
        clap.setPost(likedPost);

        UserActivity comment = new UserActivity();
        comment.setActivityId(101L);
        comment.setActivityType("RESPONSE_CREATED");
        Post rootPost = new Post();
        rootPost.setId(12L);
        rootPost.setTitle("被评论文章");
        comment.setPost(rootPost);
        Post responsePost = new Post();
        responsePost.setId(500L);
        responsePost.setContent("我发表的评论".repeat(40));
        comment.setResponsePost(responsePost);

        CursorPage<UserActivity> page = new CursorPage<>();
        page.setItems(List.of(clap, comment));
        page.setHasMore(false);
        when(activityService.getUserActivityList(any())).thenReturn(page);

        Map<String, Object> result = (Map<String, Object>) tool.execute(context,
                Map.of("activityTypes", List.of("POST_CLAPPED", "RESPONSE_CREATED")));
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(2, items.size());
        Map<String, Object> article = (Map<String, Object>) items.get(0).get("article");
        assertEquals(11L, article.get("articleId"));
        assertEquals("被赞文章", article.get("title"));
        assertEquals("作者甲", article.get("authorName"));
        Map<String, Object> response = (Map<String, Object>) items.get(1).get("response");
        assertEquals(500L, response.get("id"));
        assertEquals(200, ((String) response.get("content")).length());

        assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("activityTypes", List.of("BAD_TYPE"))));
        assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("activityTypes", List.of("POST_CLAPPED", "RESPONSE_CREATED", "POST_CLAPPED"))));
    }

    @Test
    @DisplayName("通知不传type只返回未读数；传type返回列表；非法type被拒")
    @SuppressWarnings("unchecked")
    void notifications_modes() {
        GetMyNotificationsTool tool = new GetMyNotificationsTool(notificationService);
        UnreadCountVO unread = new UnreadCountVO();
        unread.setReplyCount(2L);
        unread.setLikeCount(3L);
        unread.setFollowCount(1L);
        when(notificationService.getUnreadCount(1L)).thenReturn(unread);

        Map<String, Object> countsOnly = (Map<String, Object>) tool.execute(context, Map.of());
        Map<String, Object> unreadCounts = (Map<String, Object>) countsOnly.get("unreadCounts");
        assertEquals(2L, unreadCounts.get("replyCount"));
        assertEquals(3L, unreadCounts.get("likeCount"));
        assertFalse(countsOnly.containsKey("items"));

        NotificationVO vo = new NotificationVO();
        vo.setId(900L);
        vo.setType("LIKE_ARTICLE");
        vo.setActorId(8L);
        vo.setActorUsername("作者甲");
        vo.setTargetType("ARTICLE");
        vo.setTargetId(11L);
        vo.setIsNew(1);
        vo.setCreateTime(LocalDateTime.of(2026, 12, 28, 9, 0));
        NotificationCursorPage<NotificationVO> page = new NotificationCursorPage<>();
        page.setItems(List.of(vo));
        page.setHasMore(true);
        page.setNextCursorCreatedAt(LocalDateTime.of(2026, 12, 28, 9, 0));
        page.setNextCursorId(900L);
        when(notificationService.getNotificationsByType(eq(1L), any(), eq(NotificationQueryType.LIKE), isNull()))
                .thenReturn(page);

        Map<String, Object> listed = (Map<String, Object>) tool.execute(context, Map.of("type", "like", "size", 5));
        List<Map<String, Object>> items = (List<Map<String, Object>>) listed.get("items");
        assertEquals(1, items.size());
        assertEquals("作者甲", items.get(0).get("actorUsername"));
        assertEquals(true, items.get(0).get("isNew"));
        assertEquals(true, listed.get("hasMore"));
        assertFalse(items.get(0).containsKey("recipientId"));

        assertThrows(AgentToolException.class, () -> tool.execute(context, Map.of("type", "system")));
    }

    @Test
    @DisplayName("推荐聚合关注作者与首页候选，排除已读/已赞/自己的文章")
    @SuppressWarnings("unchecked")
    void recommend_filtersAndMergesSources() {
        RecommendArticlesTool tool = new RecommendArticlesTool(
                readingHistoryService, activityService, userFollowService, articleService);

        CursorPage<ArticlePreview> history = new CursorPage<>();
        history.setItems(List.of(preview(11L, "读过的文章", 8L)));
        when(readingHistoryService.getReadingHistoryList(eq(1L), any())).thenReturn(history);

        UserActivity clap = new UserActivity();
        Post likedPost = new Post();
        likedPost.setId(12L);
        clap.setPost(likedPost);
        CursorPage<UserActivity> activities = new CursorPage<>();
        activities.setItems(List.of(clap));
        when(activityService.getUserActivityList(any())).thenReturn(activities);

        UserVO followed = new UserVO();
        followed.setId(8L);
        CursorPage<UserVO> following = new CursorPage<>();
        following.setItems(List.of(followed));
        when(userFollowService.getFollowing(eq(1L), any())).thenReturn(following);

        CursorPage<ArticlePreview> authorPage = new CursorPage<>();
        authorPage.setItems(List.of(
                preview(11L, "读过的文章", 8L),
                preview(13L, "关注作者的新文章", 8L)));
        when(articleService.getUserArticleList(any())).thenReturn(authorPage);

        CursorPage<ArticlePreview> homePage = new CursorPage<>();
        homePage.setItems(List.of(
                preview(12L, "被赞文章", 9L),
                preview(14L, "自己的文章", 1L),
                preview(15L, "首页新文章", 9L),
                preview(13L, "关注作者的新文章", 8L)));
        when(articleService.getPublicHomeArticleList(any())).thenReturn(homePage);

        Map<String, Object> result = (Map<String, Object>) tool.execute(context, Map.of());
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");

        assertEquals(2, items.size());
        assertEquals("following_author", items.get(0).get("source"));
        AgentArticleSummary first = (AgentArticleSummary) items.get(0).get("article");
        assertEquals(13L, first.articleId());
        assertEquals("home_feed", items.get(1).get("source"));
        AgentArticleSummary second = (AgentArticleSummary) items.get(1).get("article");
        assertEquals(15L, second.articleId());
        assertTrue(citationIds(context).contains(13L));
        assertTrue(citationIds(context).contains(15L));
        assertFalse(citationIds(context).contains(11L));
    }

    @Test
    @DisplayName("推荐冷启动：无历史无关注时以首页列表为候选")
    @SuppressWarnings("unchecked")
    void recommend_coldStartUsesHomeFeed() {
        RecommendArticlesTool tool = new RecommendArticlesTool(
                readingHistoryService, activityService, userFollowService, articleService);
        CursorPage<ArticlePreview> emptyArticles = new CursorPage<>();
        emptyArticles.setItems(List.of());
        CursorPage<UserActivity> emptyActivities = new CursorPage<>();
        emptyActivities.setItems(List.of());
        when(readingHistoryService.getReadingHistoryList(eq(1L), any())).thenReturn(emptyArticles);
        when(activityService.getUserActivityList(any())).thenReturn(emptyActivities);
        CursorPage<UserVO> noFollowing = new CursorPage<>();
        noFollowing.setItems(List.of());
        when(userFollowService.getFollowing(eq(1L), any())).thenReturn(noFollowing);

        CursorPage<ArticlePreview> homePage = new CursorPage<>();
        homePage.setItems(List.of(preview(21L, "首页文章", 9L)));
        when(articleService.getPublicHomeArticleList(any())).thenReturn(homePage);

        Map<String, Object> result = (Map<String, Object>) tool.execute(context, Map.of());
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(1, items.size());
        assertEquals("home_feed", items.get(0).get("source"));
        verify(articleService, org.mockito.Mockito.never()).getUserArticleList(any());
    }

    private Set<Long> citationIds(AgentTurnContext context) {
        return context.getCitations().stream()
                .map(AgentCitation::getArticleId)
                .collect(Collectors.toSet());
    }

    private ArticlePreview preview(Long id, String title, Long authorId) {
        ArticlePreview preview = new ArticlePreview();
        preview.setId(id);
        preview.setTitle(title);
        preview.setCreator(new Creator(authorId, null, "作者"));
        preview.setPublishAt(LocalDateTime.of(2026, 12, 1, 12, 0));
        return preview;
    }
}
