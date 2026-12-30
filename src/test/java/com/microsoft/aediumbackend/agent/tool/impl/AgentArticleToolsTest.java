package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentCitation;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.tool.model.AgentArticleSummary;
import com.microsoft.aediumbackend.agent.tool.model.AgentCommentSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.commen.ErrorCode;
import com.microsoft.aediumbackend.exception.BusinessException;
import com.microsoft.aediumbackend.model.dto.activity.response.Creator;
import com.microsoft.aediumbackend.model.dto.activity.response.PreviewContent;
import com.microsoft.aediumbackend.model.dto.article.request.HomeArticleListRequest;
import com.microsoft.aediumbackend.model.dto.article.request.UserArticleListRequest;
import com.microsoft.aediumbackend.model.dto.article.response.ArticleDetail;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.comment.response.CommentThreadDTO;
import com.microsoft.aediumbackend.model.dto.comment.response.CommentView;
import com.microsoft.aediumbackend.model.vo.CollectionListVO;
import com.microsoft.aediumbackend.model.vo.TopicInArticleVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CollectionListService;
import com.microsoft.aediumbackend.service.CommentService;
import com.microsoft.aediumbackend.service.search.ArticleSearchService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent 文章与评论只读工具测试")
class AgentArticleToolsTest {

    @Mock
    private ArticleService articleService;
    @Mock
    private ArticleSearchService articleSearchService;
    @Mock
    private CommentService commentService;
    @Mock
    private CollectionListService collectionListService;
    @Mock
    private AgentUserMapper agentUserMapper;

    private final AgentTurnContext context = new AgentTurnContext(1L, 2L, "turn-1");

    @Test
    @DisplayName("搜索文章保持 ES 顺序、过滤无效预览并登记引用")
    void searchArticles_preservesOrderAndCitations() throws IOException {
        when(articleSearchService.searchArticleIds("设计", 5)).thenReturn(List.of(3L, 1L, 2L));
        Map<Long, ArticlePreview> previewMap = new HashMap<>();
        previewMap.put(1L, preview(1L, "文章一"));
        previewMap.put(2L, preview(2L, "   "));
        previewMap.put(3L, preview(3L, "文章三"));
        when(articleService.getArticlePreviewByIds(List.of(3L, 1L, 2L), true)).thenReturn(previewMap);

        SearchArticlesTool tool = new SearchArticlesTool(articleSearchService, articleService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("keyword", "设计")));

        assertEquals("设计", result.get("keyword"));
        assertEquals(2, result.get("total"));
        @SuppressWarnings("unchecked")
        List<AgentArticleSummary> items = (List<AgentArticleSummary>) result.get("items");
        assertEquals(2, items.size());
        assertEquals(3L, items.get(0).articleId());
        assertEquals(1L, items.get(1).articleId());
        List<AgentCitation> citations = context.getCitations();
        assertEquals(List.of(3L, 1L), citations.stream().map(AgentCitation::getArticleId).toList());
        assertNull(result.get("message"));
    }

    @Test
    @DisplayName("搜索无结果返回提示，搜索异常返回不可用错误")
    void searchArticles_emptyAndFailure() throws IOException {
        SearchArticlesTool tool = new SearchArticlesTool(articleSearchService, articleService);
        when(articleSearchService.searchArticleIds("不存在", 5)).thenReturn(List.of());
        when(articleService.getArticlePreviewByIds(List.of(), true)).thenReturn(Map.of());

        Map<String, Object> emptyResult = castMap(tool.execute(context, Map.of("keyword", "不存在")));
        assertEquals(0, emptyResult.get("total"));
        assertEquals("未找到相关文章", emptyResult.get("message"));

        when(articleSearchService.searchArticleIds("故障", 5)).thenThrow(new IOException("ES down"));
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("keyword", "故障")));
        assertEquals("搜索服务暂时不可用", exception.getMessage());

        assertThrows(IllegalArgumentException.class, () -> tool.execute(context, Map.of()));
    }

    @Test
    @DisplayName("文章详情：长正文按首4000尾2000裁剪并登记引用")
    void getArticleDetail_truncatesLongContent() {
        String longText = "a".repeat(4500) + "b".repeat(3000);
        ArticleDetail detail = detail(10L, "长文章", longText);
        detail.setCreator(new Creator(8L, null, "作者甲"));
        detail.setExtendedPreviewContent(new PreviewContent(false, "副标题"));
        detail.setTopics(List.of(new TopicInArticleVO(1L, "技术", "tech"), new TopicInArticleVO(2L, "阅读", "read")));
        when(articleService.getArticleDetailById(10L)).thenReturn(detail);

        GetArticleDetailTool tool = new GetArticleDetailTool(articleService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("articleId", 10L)));

        assertEquals(10L, result.get("articleId"));
        assertEquals("长文章", result.get("title"));
        assertEquals("副标题", result.get("subtitle"));
        assertEquals(8L, result.get("authorId"));
        assertEquals("作者甲", result.get("authorName"));
        assertEquals(List.of("技术", "阅读"), result.get("topics"));
        assertEquals(true, result.get("contentTruncated"));
        assertEquals(7500, result.get("originalContentLength"));
        String content = (String) result.get("content");
        assertTrue(content.startsWith("a".repeat(4000)));
        assertTrue(content.endsWith("b".repeat(2000)));
        assertTrue(content.contains("中间内容已截断"));
        assertEquals(1, context.getCitations().size());
        assertEquals("长文章", context.getCitations().get(0).getTitle());
    }

    @Test
    @DisplayName("文章不存在或已删除时返回明确错误")
    void getArticleDetail_notFoundAndShortContent() {
        when(articleService.getArticleDetailById(404L))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND_ERROR, "文章不存在"));
        when(articleService.getArticleDetailById(11L)).thenReturn(detail(11L, "短文章", "短正文"));

        GetArticleDetailTool tool = new GetArticleDetailTool(articleService);
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("articleId", 404L)));
        assertEquals("文章不存在或已删除", exception.getMessage());

        Map<String, Object> shortResult = castMap(tool.execute(context, Map.of("articleId", 11L)));
        assertEquals(false, shortResult.get("contentTruncated"));
        assertEquals("短正文", shortResult.get("content"));
        assertNull(shortResult.get("subtitle"));
        assertEquals(1, context.getCitations().size());
    }

    @Test
    @DisplayName("一级评论过滤空白内容并保留回复数、游标")
    void getArticleComments_filtersBlankAndMapsCursor() {
        Map<Long, ArticlePreview> previewMap = Map.of(5L, preview(5L, "文章五"));
        when(articleService.getArticlePreviewByIds(List.of(5L), true)).thenReturn(previewMap);
        CommentView root1 = comment(100L, 9L, "正常评论");
        CommentView root2 = comment(101L, 9L, "   ");
        CommentThreadDTO thread1 = new CommentThreadDTO(root1, List.of(), 3, true);
        CommentThreadDTO thread2 = new CommentThreadDTO(root2, List.of(), 0, false);
        LocalDateTime cursorTime = LocalDateTime.of(2026, 12, 1, 12, 30);
        when(commentService.getRootComments(eq(5L), any())).thenReturn(
                new CursorPage<>(List.of(thread1, thread2), true, cursorTime, 100L));

        GetArticleCommentsTool tool = new GetArticleCommentsTool(articleService, commentService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("articleId", 5L, "size", 20)));

        ArgumentCaptor<CursorPageRequest> requestCaptor = ArgumentCaptor.forClass(CursorPageRequest.class);
        verify(commentService).getRootComments(eq(5L), requestCaptor.capture());
        assertEquals(20, requestCaptor.getValue().getSize());
        @SuppressWarnings("unchecked")
        List<AgentCommentSummary> items = (List<AgentCommentSummary>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(100L, items.get(0).commentId());
        assertEquals(3, items.get(0).replyCount());
        assertEquals(true, result.get("hasMore"));
        assertEquals("2026-12-01T12:30:00|100", result.get("nextCursor"));
        assertEquals(1, context.getCitations().size());

        when(articleService.getArticlePreviewByIds(List.of(6L), true)).thenReturn(Map.of());
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("articleId", 6L)));
        assertEquals("文章不存在或已删除", exception.getMessage());
    }

    @Test
    @DisplayName("评论回复过滤空白内容并支持游标")
    void getArticleCommentReplies_filtersBlank() {
        when(articleService.getArticlePreviewByIds(List.of(5L), true)).thenReturn(Map.of(5L, preview(5L, "文章五")));
        CommentView reply1 = comment(201L, 9L, "回复内容");
        reply1.setParentId(100L);
        reply1.setReplyToUserId(10L);
        reply1.setReplyToUsername("被回复者");
        CommentView reply2 = comment(202L, 9L, "");
        reply2.setParentId(100L);
        when(commentService.getRepliesForRoot(eq(5L), eq(100L), any())).thenReturn(
                new CursorPage<>(List.of(reply1, reply2), false, cursorTime(), 202L));

        GetArticleCommentRepliesTool tool = new GetArticleCommentRepliesTool(articleService, commentService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("articleId", 5L, "rootId", 100L)));

        @SuppressWarnings("unchecked")
        List<AgentCommentSummary> items = (List<AgentCommentSummary>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(201L, items.get(0).commentId());
        assertEquals("被回复者", items.get(0).replyToUsername());
        assertNull(items.get(0).replyCount());
        assertEquals(false, result.get("hasMore"));
        assertNull(result.get("nextCursor"));
    }

    @Test
    @DisplayName("首页文章列表转换游标并登记引用")
    void listHomeArticles_convertsCursorAndCitations() {
        when(articleService.getPublicHomeArticleList(any())).thenReturn(
                new CursorPage<>(List.of(preview(7L, "首页文章"), ArticlePreview.getDeletedUnavailableArticlePreview(8L)),
                        true, LocalDateTime.of(2026, 12, 2, 8, 0), 7L));

        ListHomeArticlesTool tool = new ListHomeArticlesTool(articleService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("size", 5)));
        ArgumentCaptor<HomeArticleListRequest> captor = ArgumentCaptor.forClass(HomeArticleListRequest.class);
        verify(articleService).getPublicHomeArticleList(captor.capture());
        assertEquals(5, captor.getValue().getSize());
        @SuppressWarnings("unchecked")
        List<AgentArticleSummary> items = (List<AgentArticleSummary>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(7L, items.get(0).articleId());
        assertEquals(true, result.get("hasMore"));
        assertEquals("2026-12-02T08:00:00|7", result.get("nextCursor"));
        assertEquals(1, context.getCitations().size());

        String cursor = AgentCursorCodec.encode(LocalDateTime.of(2026, 12, 2, 8, 0), 7L);
        tool.execute(context, Map.of("cursor", cursor, "size", 5));
        verify(articleService, org.mockito.Mockito.times(2)).getPublicHomeArticleList(captor.capture());
        assertEquals(LocalDateTime.of(2026, 12, 2, 8, 0), captor.getValue().getLastCreatedAt());
        assertEquals(7L, captor.getValue().getLastId());
    }

    @Test
    @DisplayName("用户文章列表返回总数、过滤无效预览并登记引用与用户注记")
    void listUserArticles_returnsTotalCitationsAndCursor() {
        AgentUserProfileRow row = new AgentUserProfileRow();
        row.setId(21L);
        row.setUsername("lawyerxie");
        when(agentUserMapper.findPublicProfile(21L)).thenReturn(row);
        when(articleService.count(any())).thenReturn(15L);
        when(articleService.getUserArticleList(any())).thenReturn(
                new CursorPage<>(List.of(preview(7L, "灿烂的向日葵"), ArticlePreview.getDeletedUnavailableArticlePreview(8L)),
                        true, LocalDateTime.of(2026, 11, 10, 8, 0), 7L));

        ListUserArticlesTool tool = new ListUserArticlesTool(articleService, agentUserMapper);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("userId", 21L, "size", 5)));
        ArgumentCaptor<UserArticleListRequest> captor = ArgumentCaptor.forClass(UserArticleListRequest.class);
        verify(articleService).getUserArticleList(captor.capture());
        assertEquals(21L, captor.getValue().getUserId());
        assertEquals(5, captor.getValue().getSize());
        assertEquals(15L, result.get("total"));
        assertEquals("lawyerxie", result.get("username"));
        @SuppressWarnings("unchecked")
        List<AgentArticleSummary> items = (List<AgentArticleSummary>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(7L, items.get(0).articleId());
        assertEquals(true, result.get("hasMore"));
        assertEquals("2026-11-10T08:00:00|7", result.get("nextCursor"));
        assertEquals(1, context.getCitations().size());
        assertEquals(1, context.getUserRefs().size());
        assertEquals("lawyerxie", context.getUserRefs().get(0).getUsername());

        String cursor = AgentCursorCodec.encode(LocalDateTime.of(2026, 11, 10, 8, 0), 7L);
        tool.execute(context, Map.of("userId", 21L, "cursor", cursor, "size", 5));
        verify(articleService, org.mockito.Mockito.times(2)).getUserArticleList(captor.capture());
        assertEquals(LocalDateTime.of(2026, 11, 10, 8, 0), captor.getValue().getLastCreatedAt());
        assertEquals(7L, captor.getValue().getLastId());
    }

    @Test
    @DisplayName("用户文章列表对不存在用户报错且不查文章")
    void listUserArticles_unknownUserThrows() {
        when(agentUserMapper.findPublicProfile(404L)).thenReturn(null);
        ListUserArticlesTool tool = new ListUserArticlesTool(articleService, agentUserMapper);
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("userId", 404L)));
        assertTrue(exception.getMessage().contains("用户不存在"));
        verify(articleService, never()).getUserArticleList(any());
    }

    @Test
    @DisplayName("我的收藏夹仅返回脱敏字段")
    void getMyCollectionLists_returnsSafeFields() {
        CollectionListVO list = new CollectionListVO();
        list.setId(3L);
        list.setUserId(1L);
        list.setName("阅读清单");
        list.setDescription("一些文章");
        list.setIsDefault(1);
        list.setIsPublic(0);
        list.setArticleCount(4);
        when(collectionListService.getUserLists(1L)).thenReturn(List.of(list));

        GetMyCollectionListsTool tool = new GetMyCollectionListsTool(collectionListService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of()));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(Set.of("listId", "name", "description", "isDefault", "isPublic", "articleCount"),
                items.get(0).keySet());
        assertEquals(3L, items.get(0).get("listId"));
        assertEquals(true, items.get(0).get("isDefault"));
        assertEquals(false, items.get(0).get("isPublic"));
        assertEquals(4, items.get(0).get("articleCount"));
        assertFalse(items.get(0).containsKey("userId"));
    }

    @Test
    @DisplayName("收藏夹文章过滤已删除文章并按20篇截断")
    void getCollectionListArticles_filtersDeletedAndLimits() {
        List<ArticlePreview> previews = new ArrayList<>();
        previews.add(ArticlePreview.getDeletedUnavailableArticlePreview(999L));
        for (long i = 1; i <= 21; i++) {
            previews.add(preview(i, "收藏文章" + i));
        }
        when(collectionListService.getListArticles(3L)).thenReturn(previews);

        GetCollectionListArticlesTool tool = new GetCollectionListArticlesTool(collectionListService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("listId", 3L)));

        @SuppressWarnings("unchecked")
        List<AgentArticleSummary> items = (List<AgentArticleSummary>) result.get("items");
        assertEquals(20, items.size());
        assertEquals(1L, items.get(0).articleId());
        assertEquals(20L, items.get(19).articleId());
        assertEquals(21, result.get("total"));
        assertEquals(true, result.get("truncated"));
        assertEquals(20, context.getCitations().size());
        assertTrue(context.getCitations().stream().noneMatch(c -> c.getArticleId().equals(999L)));
    }

    @Test
    @DisplayName("收藏夹无权限错误向上抛出")
    void getCollectionListArticles_authErrorPropagates() {
        when(collectionListService.getListArticles(4L))
                .thenThrow(new BusinessException(ErrorCode.NO_AUTH, "无权限访问该收藏夹"));
        GetCollectionListArticlesTool tool = new GetCollectionListArticlesTool(collectionListService);
        BusinessException exception = assertThrows(BusinessException.class,
                () -> tool.execute(context, Map.of("listId", 4L)));
        assertEquals(ErrorCode.NO_AUTH.getCode(), exception.getCode());
    }

    private LocalDateTime cursorTime() {
        return LocalDateTime.of(2026, 12, 1, 12, 0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }

    private ArticlePreview preview(Long id, String title) {
        ArticlePreview preview = new ArticlePreview();
        preview.setId(id);
        preview.setTitle(title);
        preview.setCreator(new Creator(8L, null, "作者"));
        preview.setExtendedPreviewContent(new PreviewContent(false, "副标题" + id));
        preview.setPublishAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        preview.setClapCount(12);
        preview.setResponseCount(3);
        return preview;
    }

    private ArticleDetail detail(Long id, String title, String plainText) {
        ArticleDetail detail = new ArticleDetail();
        detail.setId(id);
        detail.setTitle(title);
        detail.setContent("[{\"content\":[{\"text\":\"" + plainText + "\"}]}]");
        detail.setPublishAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        detail.setClapCount(5);
        detail.setResponseCount(2);
        return detail;
    }

    private CommentView comment(Long id, Long userId, String content) {
        CommentView view = new CommentView();
        view.setId(id);
        view.setUserId(userId);
        view.setUsername("评论者");
        view.setContent(content);
        view.setCreatedAt(LocalDateTime.of(2026, 12, 1, 11, 0));
        view.setLikeCount(2);
        return view;
    }
}
