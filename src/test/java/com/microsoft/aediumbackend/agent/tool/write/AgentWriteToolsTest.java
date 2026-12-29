package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.activity.response.Creator;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.like.LikeActionRequest;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusResult;
import com.microsoft.aediumbackend.model.dto.repost.request.RepostRequest;
import com.microsoft.aediumbackend.model.dto.repost.response.RepostState;
import com.microsoft.aediumbackend.model.entity.Comment;
import com.microsoft.aediumbackend.model.vo.ArticleCollectStatusVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CollectionListService;
import com.microsoft.aediumbackend.service.CommentService;
import com.microsoft.aediumbackend.service.UserFollowService;
import com.microsoft.aediumbackend.service.UserLikeService;
import com.microsoft.aediumbackend.service.repost.RepostService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Agent 写工具提案校验与执行映射测试")
class AgentWriteToolsTest {

    @Mock
    private ArticleService articleService;
    @Mock
    private CommentService commentService;
    @Mock
    private UserLikeService userLikeService;
    @Mock
    private CollectionListService collectionListService;
    @Mock
    private UserFollowService userFollowService;
    @Mock
    private RepostService repostService;
    @Mock
    private AgentUserMapper agentUserMapper;

    private final AgentTurnContext context = new AgentTurnContext(1L, 2L, "turn-1");

    private LikeTargetWriteTool likeTool;
    private UnlikeTargetWriteTool unlikeTool;
    private CollectArticleWriteTool collectTool;
    private UncollectArticleWriteTool uncollectTool;
    private FollowUserWriteTool followTool;
    private UnfollowUserWriteTool unfollowTool;
    private CreateCommentWriteTool commentTool;
    private RepostArticleWriteTool repostTool;
    private DeleteRepostWriteTool deleteRepostTool;

    @BeforeEach
    void setUp() {
        likeTool = new LikeTargetWriteTool(userLikeService, articleService, commentService);
        unlikeTool = new UnlikeTargetWriteTool(userLikeService, articleService, commentService);
        collectTool = new CollectArticleWriteTool(collectionListService, articleService);
        uncollectTool = new UncollectArticleWriteTool(collectionListService, articleService);
        followTool = new FollowUserWriteTool(userFollowService, agentUserMapper);
        unfollowTool = new UnfollowUserWriteTool(userFollowService, agentUserMapper);
        commentTool = new CreateCommentWriteTool(commentService, articleService);
        repostTool = new RepostArticleWriteTool(repostService, articleService);
        deleteRepostTool = new DeleteRepostWriteTool(repostService, articleService);
    }

    @Test
    @DisplayName("点赞提案校验文章存在、非本人且未点赞，确认后调用既有服务")
    void likeTarget_prepareAndExecute() {
        stubArticle(12L, "设计文章", 8L);
        when(userLikeService.batchStatus(any())).thenReturn(new LikeBatchStatusResult(Map.of()));

        AgentActionDraft draft = likeTool.prepare(context, Map.of("targetType", 1, "targetId", 12L));
        assertEquals(Map.of("targetType", 1, "targetId", 12L), draft.params());
        assertEquals("给文章《设计文章》点赞", draft.previewSummary());
        assertFalse(draft.editable());

        likeTool.executeConfirmed(1L, draft.params());
        verify(userLikeService).handleAction(new LikeActionRequest(1, 12L, 1));
    }

    @Test
    @DisplayName("点赞自己的文章、已点赞、目标不存在时拒绝提案")
    void likeTarget_validation() {
        stubArticle(12L, "我的文章", 1L);
        AgentToolException own = assertThrows(AgentToolException.class,
                () -> likeTool.prepare(context, Map.of("targetType", 1, "targetId", 12L)));
        assertEquals("不能点赞自己的文章", own.getMessage());

        when(articleService.getArticlePreviewByIds(anyList(), eq(false))).thenReturn(Map.of());
        AgentToolException missing = assertThrows(AgentToolException.class,
                () -> likeTool.prepare(context, Map.of("targetType", 1, "targetId", 99L)));
        assertEquals("文章不存在或已删除", missing.getMessage());

        stubArticle(13L, "他人文章", 8L);
        when(userLikeService.batchStatus(any())).thenReturn(new LikeBatchStatusResult(Map.of("13", true)));
        AgentToolException liked = assertThrows(AgentToolException.class,
                () -> likeTool.prepare(context, Map.of("targetType", 1, "targetId", 13L)));
        assertEquals("已经点过赞了，无需重复操作", liked.getMessage());

        when(userLikeService.batchStatus(any())).thenReturn(new LikeBatchStatusResult(Map.of("13", false)));
        AgentToolException notLiked = assertThrows(AgentToolException.class,
                () -> unlikeTool.prepare(context, Map.of("targetType", 1, "targetId", 13L)));
        assertEquals("尚未点赞，无需取消", notLiked.getMessage());

        AgentToolException badType = assertThrows(AgentToolException.class,
                () -> likeTool.prepare(context, Map.of("targetType", 3, "targetId", 13L)));
        assertEquals("targetType 只能是 1（文章）或 2（评论）", badType.getMessage());
    }

    @Test
    @DisplayName("评论取消点赞要求已点赞；已点赞时重复点赞被拒")
    void unlikeTarget_commentAndConflict() {
        Comment comment = new Comment();
        comment.setId(30L);
        when(commentService.getById(30L)).thenReturn(comment);
        when(userLikeService.batchStatus(any())).thenReturn(new LikeBatchStatusResult(Map.of("30", true)));

        AgentActionDraft draft = unlikeTool.prepare(context, Map.of("targetType", 2, "targetId", 30L));
        assertEquals("取消点赞评论 #30", draft.previewSummary());

        unlikeTool.executeConfirmed(1L, draft.params());
        verify(userLikeService).handleAction(new LikeActionRequest(2, 30L, 2));

        AgentToolException liked = assertThrows(AgentToolException.class,
                () -> likeTool.prepare(context, Map.of("targetType", 2, "targetId", 30L)));
        assertEquals("已经点过赞了，无需重复操作", liked.getMessage());
    }

    @Test
    @DisplayName("收藏提案限定本人收藏夹并识别重复收藏")
    void collectArticle_validation() {
        stubArticle(12L, "设计文章", 8L);
        when(collectionListService.getArticleCollectStatus(12L)).thenReturn(List.of(
                new ArticleCollectStatusVO(3L, "技术清单", 0, 1, true),
                new ArticleCollectStatusVO(4L, "默认收藏夹", 1, 1, false)
        ));

        AgentActionDraft draft = collectTool.prepare(context, Map.of("articleId", 12L));
        assertEquals(Map.of("articleId", 12L), draft.params());
        assertEquals("收藏文章《设计文章》到「默认收藏夹」", draft.previewSummary());

        AgentToolException otherList = assertThrows(AgentToolException.class,
                () -> collectTool.prepare(context, Map.of("articleId", 12L, "listId", 999L)));
        assertEquals("收藏夹不存在或不属于当前用户", otherList.getMessage());

        AgentToolException duplicated = assertThrows(AgentToolException.class,
                () -> collectTool.prepare(context, Map.of("articleId", 12L, "listId", 3L)));
        assertEquals("该文章已在收藏夹「技术清单」中", duplicated.getMessage());

        collectTool.executeConfirmed(1L, Map.of("articleId", 12L));
        verify(collectionListService).addArticleToList(12L, null);
    }

    @Test
    @DisplayName("取消收藏要求文章在列表中，确认后按快照执行")
    void uncollectArticle_validation() {
        stubArticle(12L, "设计文章", 8L);
        when(collectionListService.getArticleCollectStatus(12L)).thenReturn(List.of(
                new ArticleCollectStatusVO(3L, "技术清单", 0, 1, true)
        ));

        AgentActionDraft draft = uncollectTool.prepare(context, Map.of("articleId", 12L, "listId", 3L));
        assertEquals("从「技术清单」取消收藏《设计文章》", draft.previewSummary());

        uncollectTool.executeConfirmed(1L, draft.params());
        verify(collectionListService).removeArticleFromList(3L, 12L);

        when(collectionListService.getArticleCollectStatus(13L)).thenReturn(List.of(
                new ArticleCollectStatusVO(3L, "技术清单", 0, 1, false)
        ));
        stubArticle(13L, "另一篇", 8L);
        AgentToolException notIn = assertThrows(AgentToolException.class,
                () -> uncollectTool.prepare(context, Map.of("articleId", 13L, "listId", 3L)));
        assertEquals("该文章不在收藏夹「技术清单」中", notIn.getMessage());
    }

    @Test
    @DisplayName("关注提案拒绝自己、重复关注与超限")
    void followUser_validation() {
        AgentToolException self = assertThrows(AgentToolException.class,
                () -> followTool.prepare(context, Map.of("targetUserId", 1L)));
        assertEquals("不能关注自己", self.getMessage());

        when(agentUserMapper.findPublicProfile(21L)).thenReturn(profile(21L, "作者甲", 0));
        when(agentUserMapper.findPublicProfile(1L)).thenReturn(profile(1L, "我", 5000));
        when(userFollowService.getCurrentUserBatchFollowStatus(List.of(21L), 1L)).thenReturn(Map.of(21L, false));
        AgentToolException limit = assertThrows(AgentToolException.class,
                () -> followTool.prepare(context, Map.of("targetUserId", 21L)));
        assertEquals("关注数量已达上限（5000），无法再关注", limit.getMessage());

        when(userFollowService.getCurrentUserBatchFollowStatus(List.of(21L), 1L)).thenReturn(Map.of(21L, true));
        AgentToolException already = assertThrows(AgentToolException.class,
                () -> followTool.prepare(context, Map.of("targetUserId", 21L)));
        assertEquals("已经关注过「作者甲」", already.getMessage());

        when(agentUserMapper.findPublicProfile(22L)).thenReturn(null);
        AgentToolException missing = assertThrows(AgentToolException.class,
                () -> followTool.prepare(context, Map.of("targetUserId", 22L)));
        assertEquals("用户不存在", missing.getMessage());
    }

    @Test
    @DisplayName("关注与取关确认后映射到既有 handleAction")
    void followAndUnfollow_execute() {
        when(agentUserMapper.findPublicProfile(21L)).thenReturn(profile(21L, "作者甲", 0));
        when(agentUserMapper.findPublicProfile(1L)).thenReturn(profile(1L, "我", 10));
        when(userFollowService.getCurrentUserBatchFollowStatus(List.of(21L), 1L))
                .thenReturn(Map.of(21L, false), Map.of(21L, true));

        AgentActionDraft follow = followTool.prepare(context, Map.of("targetUserId", 21L));
        assertEquals("关注用户「作者甲」", follow.previewSummary());
        followTool.executeConfirmed(1L, follow.params());
        verify(userFollowService).handleAction(new com.microsoft.aediumbackend.model.dto.follow.FollowActionRequest(21L, 1));

        AgentActionDraft unfollow = unfollowTool.prepare(context, Map.of("targetUserId", 21L));
        assertEquals("取消关注用户「作者甲」", unfollow.previewSummary());
        unfollowTool.executeConfirmed(1L, unfollow.params());
        verify(userFollowService).handleAction(new com.microsoft.aediumbackend.model.dto.follow.FollowActionRequest(21L, 2));
    }

    @Test
    @DisplayName("评论提案校验长度与父评论归属，是唯一可编辑动作")
    void createComment_validationAndEditable() {
        stubArticle(12L, "设计文章", 8L);
        Comment parent = new Comment();
        parent.setId(30L);
        parent.setArticleId(12L);
        when(commentService.getById(30L)).thenReturn(parent);

        AgentActionDraft draft = commentTool.prepare(context,
                Map.of("articleId", 12L, "content", "写得好", "parentId", 30L));
        assertTrue(draft.editable());
        assertEquals("在文章《设计文章》下回复评论 #30：写得好", draft.previewSummary());

        commentTool.executeConfirmed(1L, Map.of("articleId", 12L, "content", "最终内容", "parentId", 30L));
        verify(commentService).addComment(eq(12L), eq(1L), any());

        AgentToolException tooLong = assertThrows(AgentToolException.class,
                () -> commentTool.prepare(context, Map.of("articleId", 12L, "content", "a".repeat(2001))));
        assertEquals("评论内容不能超过2000字", tooLong.getMessage());

        Comment foreign = new Comment();
        foreign.setId(31L);
        foreign.setArticleId(99L);
        when(commentService.getById(31L)).thenReturn(foreign);
        AgentToolException wrongParent = assertThrows(AgentToolException.class,
                () -> commentTool.prepare(context, Map.of("articleId", 12L, "content", "回复", "parentId", 31L)));
        assertEquals("要回复的评论不存在或不属于该文章", wrongParent.getMessage());
    }

    @Test
    @DisplayName("转发提案拒绝本人文章、重复转发与超长按语")
    void repostArticle_validation() {
        stubArticle(12L, "我的文章", 1L);
        AgentToolException own = assertThrows(AgentToolException.class,
                () -> repostTool.prepare(context, Map.of("articleId", 12L)));
        assertEquals("不能转发自己的文章", own.getMessage());

        stubArticle(13L, "他人文章", 8L);
        when(repostService.getRepostStateForUser(1L, 13L)).thenReturn(new RepostState(1L, 13L, true, null));
        AgentToolException reposted = assertThrows(AgentToolException.class,
                () -> repostTool.prepare(context, Map.of("articleId", 13L)));
        assertEquals("已经转发过这篇文章", reposted.getMessage());

        when(repostService.getRepostStateForUser(1L, 13L)).thenReturn(new RepostState(1L, 13L, false, null));
        AgentToolException longNote = assertThrows(AgentToolException.class,
                () -> repostTool.prepare(context, Map.of("articleId", 13L, "note", "n".repeat(281))));
        assertEquals("转发按语不能超过280字", longNote.getMessage());

        AgentActionDraft draft = repostTool.prepare(context, Map.of("articleId", 13L, "note", "推荐一读"));
        assertEquals("转发文章《他人文章》，按语：推荐一读", draft.previewSummary());

        ArgumentCaptor<RepostRequest> captor = ArgumentCaptor.forClass(RepostRequest.class);
        repostTool.executeConfirmed(1L, draft.params());
        verify(repostService).repostAnArticle(eq(1L), captor.capture());
        assertEquals(13L, captor.getValue().getArticleId());
        assertEquals("推荐一读", captor.getValue().getNote());
    }

    @Test
    @DisplayName("删除转发要求存在本人转发记录")
    void deleteRepost_validation() {
        when(repostService.getRepostStateForUser(1L, 12L)).thenReturn(new RepostState(1L, 12L, false, null));
        AgentToolException missing = assertThrows(AgentToolException.class,
                () -> deleteRepostTool.prepare(context, Map.of("articleId", 12L)));
        assertEquals("没有找到你对这篇文章的转发记录", missing.getMessage());

        when(repostService.getRepostStateForUser(1L, 12L)).thenReturn(new RepostState(1L, 12L, true, "按语"));
        stubArticle(12L, "设计文章", 8L);
        AgentActionDraft draft = deleteRepostTool.prepare(context, Map.of("articleId", 12L));
        assertEquals("删除对文章《设计文章》的转发", draft.previewSummary());
        deleteRepostTool.executeConfirmed(1L, draft.params());
        verify(repostService).deleteRepost(1L, 12L);
    }

    @Test
    @DisplayName("写工具直接执行路径一律拒绝")
    void abstractWriteTool_executeAlwaysThrows() {
        AgentToolException exception = assertThrows(AgentToolException.class,
                () -> likeTool.execute(context, Map.of("targetType", 1, "targetId", 12L)));
        assertTrue(exception.getMessage().contains("必须由用户确认"));
        verify(userLikeService, never()).handleAction(any());
    }

    private void stubArticle(Long id, String title, Long authorId) {
        ArticlePreview preview = new ArticlePreview();
        preview.setId(id);
        preview.setTitle(title);
        preview.setCreator(new Creator(authorId, null, "作者"));
        when(articleService.getArticlePreviewByIds(List.of(id), false)).thenReturn(Map.of(id, preview));
    }

    private AgentUserProfileRow profile(Long id, String username, Integer followingCount) {
        AgentUserProfileRow row = new AgentUserProfileRow();
        row.setId(id);
        row.setUsername(username);
        row.setFollowingCount(followingCount);
        return row;
    }
}
