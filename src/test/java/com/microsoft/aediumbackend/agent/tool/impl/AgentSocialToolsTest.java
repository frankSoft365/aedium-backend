package com.microsoft.aediumbackend.agent.tool.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.dto.AgentUserRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.tool.model.AgentUserSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.dto.follow.FollowBatchStatusResult;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusRequest;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusResult;
import com.microsoft.aediumbackend.model.dto.repost.response.RepostState;
import com.microsoft.aediumbackend.model.dto.user.response.UserBriefDTO;
import com.microsoft.aediumbackend.model.enums.LikeTargetType;
import com.microsoft.aediumbackend.model.vo.ArticleCollectStatusVO;
import com.microsoft.aediumbackend.model.vo.UserVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CollectionListService;
import com.microsoft.aediumbackend.service.UserFollowService;
import com.microsoft.aediumbackend.service.UserLikeService;
import com.microsoft.aediumbackend.service.UserService;
import com.microsoft.aediumbackend.service.repost.RepostService;
import com.microsoft.aediumbackend.model.dto.activity.response.Creator;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent 互动状态与用户只读工具测试")
class AgentSocialToolsTest {

    @Mock
    private UserLikeService userLikeService;
    @Mock
    private CollectionListService collectionListService;
    @Mock
    private RepostService repostService;
    @Mock
    private UserFollowService userFollowService;
    @Mock
    private ArticleService articleService;
    @Mock
    private UserService userService;
    @Mock
    private AgentUserMapper agentUserMapper;

    private final AgentTurnContext context = new AgentTurnContext(1L, 2L, "turn-1");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("批量查询文章与用户互动状态并区分不存在目标")
    void getInteractionState_success() {
        ArticlePreview preview = new ArticlePreview();
        preview.setId(11L);
        preview.setTitle("互动文章");
        preview.setCreator(new Creator(3L, null, "作者"));
        when(articleService.getArticlePreviewByIds(List.of(11L, 999L), false))
                .thenReturn(Map.of(11L, preview));
        when(userLikeService.batchStatus(any())).thenReturn(
                new LikeBatchStatusResult(Map.of("11", true)));
        when(collectionListService.getArticleCollectStatus(11L)).thenReturn(List.of(
                new ArticleCollectStatusVO(1L, "默认收藏夹", 1, 1, true),
                new ArticleCollectStatusVO(2L, "私人收藏夹", 0, 0, false)
        ));
        when(repostService.getRepostStateForUser(1L, 11L))
                .thenReturn(new RepostState(1L, 11L, true, "转发备注"));
        UserBriefDTO brief = new UserBriefDTO();
        brief.setId(21L);
        brief.setUsername("目标用户");
        when(userService.getUsersBriefByIds(Set.of(21L, 888L))).thenReturn(Map.of(21L, brief));
        when(userFollowService.getCurrentUserBatchFollowStatus(List.of(21L), 1L))
                .thenReturn(Map.of(21L, true));

        GetInteractionStateTool tool = new GetInteractionStateTool(userLikeService, collectionListService,
                repostService, userFollowService, articleService, userService);
        Map<String, Object> result = castMap(tool.execute(context, Map.of(
                "articleIds", List.of("11", 999),
                "userIds", List.of(21, "888")
        )));

        ArgumentCaptor<LikeBatchStatusRequest> likeCaptor = ArgumentCaptor.forClass(LikeBatchStatusRequest.class);
        verify(userLikeService).batchStatus(likeCaptor.capture());
        assertEquals(LikeTargetType.ARTICLE.getCode(), likeCaptor.getValue().getTargetType());
        assertEquals(List.of(11L), likeCaptor.getValue().getTargetIds());

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> articles = (List<Map<String, Object>>) result.get("articles");
        assertEquals(1, articles.size());
        Map<String, Object> articleState = articles.get(0);
        assertEquals(11L, articleState.get("articleId"));
        assertEquals(true, articleState.get("liked"));
        assertEquals(true, articleState.get("collected"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lists = (List<Map<String, Object>>) articleState.get("collectedLists");
        assertEquals(1, lists.size());
        assertEquals(1L, lists.get(0).get("listId"));
        assertEquals("默认收藏夹", lists.get(0).get("listName"));
        assertEquals(true, lists.get(0).get("isDefault"));
        assertEquals(true, lists.get(0).get("isPublic"));
        assertEquals(true, articleState.get("reposted"));
        assertEquals("转发备注", articleState.get("repostNote"));
        assertEquals(List.of(999L), result.get("notFoundArticleIds"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> users = (List<Map<String, Object>>) result.get("users");
        assertEquals(1, users.size());
        assertEquals(21L, users.get(0).get("userId"));
        assertEquals(true, users.get(0).get("followed"));
        assertEquals(List.of(888L), result.get("notFoundUserIds"));
    }

    @Test
    @DisplayName("互动状态查询未提供任何目标时返回参数错误")
    void getInteractionState_requiresAtLeastOneTarget() {
        GetInteractionStateTool tool = new GetInteractionStateTool(userLikeService, collectionListService,
                repostService, userFollowService, articleService, userService);
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of()));
        assertEquals("articleIds 和 userIds 至少提供一项", exception.getMessage());
    }

    @Test
    @DisplayName("用户公开资料仅返回安全字段并截断简介")
    void getUserProfile_sanitizesAndTruncates() {
        AgentUserProfileRow row = new AgentUserProfileRow();
        row.setId(21L);
        row.setUsername("读者甲");
        row.setAvatar("https://example.com/a.png");
        row.setBio("b".repeat(1200));
        row.setAbout("a".repeat(2600));
        row.setFollowerCount(5);
        row.setFollowingCount(7);
        row.setMemberSince(LocalDateTime.of(2026, 1, 2, 3, 4, 5));
        when(agentUserMapper.findPublicProfile(21L)).thenReturn(row);

        GetUserProfileTool tool = new GetUserProfileTool(agentUserMapper);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("userId", 21L)));

        assertEquals(Set.of("userId", "username", "avatar", "bio", "about",
                        "followerCount", "followingCount", "memberSince"),
                result.keySet());
        assertEquals(21L, result.get("userId"));
        assertEquals("读者甲", result.get("username"));
        assertEquals(5, result.get("followerCount"));
        assertEquals(7, result.get("followingCount"));
        assertEquals("2026-01-02T03:04:05", result.get("memberSince"));
        assertEquals(1000, ((String) result.get("bio")).length());
        assertTrue(((String) result.get("bio")).endsWith("…(内容已截断)"));
        assertEquals(2000, ((String) result.get("about")).length());

        assertEquals(1, context.getUserRefs().size());
        assertEquals(21L, context.getUserRefs().get(0).getUserId());
        assertEquals("读者甲", context.getUserRefs().get(0).getUsername());

        when(agentUserMapper.findPublicProfile(404L)).thenReturn(null);
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> tool.execute(context, Map.of("userId", 404L)));
        assertEquals("用户不存在", exception.getMessage());
    }

    @Test
    @DisplayName("搜索用户返回脱敏列表")
    void searchUsers_returnsSafeSummaries() {
        AgentUserRow row = new AgentUserRow();
        row.setId(21L);
        row.setUsername("读者甲");
        row.setAvatar("avatar");
        when(agentUserMapper.searchUsers("读者", 10)).thenReturn(List.of(row));

        SearchUsersTool tool = new SearchUsersTool(agentUserMapper);
        Map<String, Object> result = castMap(tool.execute(context, Map.of("username", " 读者 ")));
        @SuppressWarnings("unchecked")
        List<AgentUserSummary> items = (List<AgentUserSummary>) result.get("items");
        assertEquals(1, items.size());
        assertEquals(21L, items.get(0).userId());
        assertEquals("读者甲", items.get(0).username());
        assertEquals("avatar", items.get(0).avatar());
        assertEquals(1, result.get("total"));
        verify(agentUserMapper).searchUsers("读者", 10);
        assertEquals(1, context.getUserRefs().size());
        assertEquals(21L, context.getUserRefs().get(0).getUserId());
        assertEquals("读者甲", context.getUserRefs().get(0).getUsername());
    }

    @Test
    @DisplayName("关注/粉丝列表仅输出脱敏用户字段并支持游标")
    void followingAndFollowers_sanitizeUserFields() throws Exception {
        UserVO user = new UserVO();
        user.setId(21L);
        user.setUsername("读者甲");
        user.setImage("avatar");
        user.setEmail("secret@example.com");
        user.setUserRole(1);
        LocalDateTime time = LocalDateTime.of(2026, 12, 1, 9, 0);
        when(userFollowService.getFollowing(eq(1L), any())).thenReturn(
                new CursorPage<>(List.of(user), true, time, 21L));
        when(userFollowService.getFollowers(eq(21L), any())).thenReturn(
                new CursorPage<>(List.of(user), false, null, null));

        GetFollowingTool followingTool = new GetFollowingTool(userFollowService);
        Map<String, Object> following = castMap(followingTool.execute(context, Map.of(
                "cursor", "2026-12-01T09:00|21", "size", 5)));
        GetFollowersTool followersTool = new GetFollowersTool(userFollowService);
        Map<String, Object> followers = castMap(followersTool.execute(context, Map.of("userId", 21L)));

        assertEquals(1L, following.get("userId"));
        @SuppressWarnings("unchecked")
        List<AgentUserSummary> followingItems = (List<AgentUserSummary>) following.get("items");
        assertEquals(1, followingItems.size());
        assertEquals(21L, followingItems.get(0).userId());
        assertEquals(true, following.get("hasMore"));
        assertEquals("2026-12-01T09:00:00|21", following.get("nextCursor"));

        assertEquals(21L, followers.get("userId"));
        assertEquals(false, followers.get("hasMore"));
        String json = objectMapper.writeValueAsString(following);
        assertTrue(json.contains("\"username\":\"读者甲\""));
        assertFalse(json.contains("secret@example.com"));
        assertFalse(json.contains("userRole"));

        ArgumentCaptor<CursorPageRequest> captor = ArgumentCaptor.forClass(CursorPageRequest.class);
        verify(userFollowService).getFollowing(eq(1L), captor.capture());
        assertEquals(5, captor.getValue().getSize());
        assertEquals(time, captor.getValue().getLastCreatedAt());
        assertEquals(21L, captor.getValue().getLastId());
        assertEquals(1, context.getUserRefs().size());
        assertEquals(21L, context.getUserRefs().get(0).getUserId());
        assertEquals("读者甲", context.getUserRefs().get(0).getUsername());
    }

    @Test
    @DisplayName("关注列表服务异常向上抛出BusinessException")
    void followers_propagatesBusinessException() {
        when(userFollowService.getFollowers(eq(1L), any()))
                .thenThrow(new com.microsoft.aediumbackend.exception.BusinessException(
                        com.microsoft.aediumbackend.commen.ErrorCode.PARAM_ERROR, "用户不存在"));
        GetFollowersTool tool = new GetFollowersTool(userFollowService);
        assertThrows(com.microsoft.aediumbackend.exception.BusinessException.class,
                () -> tool.execute(context, Map.of()));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
