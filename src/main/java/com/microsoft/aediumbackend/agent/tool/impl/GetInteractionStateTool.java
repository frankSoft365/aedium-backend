package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.article.response.ArticlePreview;
import com.microsoft.aediumbackend.model.dto.follow.FollowBatchStatusRequest;
import com.microsoft.aediumbackend.model.dto.follow.FollowBatchStatusResult;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusRequest;
import com.microsoft.aediumbackend.model.dto.like.LikeBatchStatusResult;
import com.microsoft.aediumbackend.model.dto.repost.response.RepostState;
import com.microsoft.aediumbackend.model.dto.user.response.UserBriefDTO;
import com.microsoft.aediumbackend.model.enums.LikeTargetType;
import com.microsoft.aediumbackend.model.vo.ArticleCollectStatusVO;
import com.microsoft.aediumbackend.service.ArticleService;
import com.microsoft.aediumbackend.service.CollectionListService;
import com.microsoft.aediumbackend.service.UserFollowService;
import com.microsoft.aediumbackend.service.UserLikeService;
import com.microsoft.aediumbackend.service.UserService;
import com.microsoft.aediumbackend.service.repost.RepostService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GetInteractionStateTool implements AgentTool {

    private static final int MAX_BATCH_SIZE = 20;

    private final UserLikeService userLikeService;
    private final CollectionListService collectionListService;
    private final RepostService repostService;
    private final UserFollowService userFollowService;
    private final ArticleService articleService;
    private final UserService userService;

    public GetInteractionStateTool(UserLikeService userLikeService,
                                   CollectionListService collectionListService,
                                   RepostService repostService,
                                   UserFollowService userFollowService,
                                   ArticleService articleService,
                                   UserService userService) {
        this.userLikeService = userLikeService;
        this.collectionListService = collectionListService;
        this.repostService = repostService;
        this.userFollowService = userFollowService;
        this.articleService = articleService;
        this.userService = userService;
    }

    @Override
    public String name() {
        return "get_interaction_state";
    }

    @Override
    public String description() {
        return "查询当前用户对指定文章/用户的互动状态：文章是否已点赞、是否已收藏（含所在收藏夹）、是否已转发；用户是否已关注。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "articleIds", Map.of(
                                "type", "array",
                                "items", Map.of("type", "integer"),
                                "maxItems", MAX_BATCH_SIZE,
                                "description", "文章 ID 列表，最多20个"
                        ),
                        "userIds", Map.of(
                                "type", "array",
                                "items", Map.of("type", "integer"),
                                "maxItems", MAX_BATCH_SIZE,
                                "description", "用户 ID 列表，最多20个"
                        )
                )
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        List<Long> articleIds = AgentToolArgs.optionalPositiveLongList(arguments, "articleIds", MAX_BATCH_SIZE);
        List<Long> userIds = AgentToolArgs.optionalPositiveLongList(arguments, "userIds", MAX_BATCH_SIZE);
        if (articleIds.isEmpty() && userIds.isEmpty()) {
            throw new AgentToolException("articleIds 和 userIds 至少提供一项");
        }

        List<Map<String, Object>> articleStates = new ArrayList<>();
        List<Long> notFoundArticleIds = new ArrayList<>();
        if (!articleIds.isEmpty()) {
            Map<Long, ArticlePreview> previewMap = articleService.getArticlePreviewByIds(articleIds, false);
            List<Long> validArticleIds = new ArrayList<>();
            for (Long articleId : articleIds) {
                ArticlePreview preview = previewMap.get(articleId);
                if (preview == null || preview.getTitle() == null || preview.getTitle().isBlank()) {
                    notFoundArticleIds.add(articleId);
                } else {
                    validArticleIds.add(articleId);
                }
            }

            Map<String, Boolean> likedMap = new HashMap<>();
            if (!validArticleIds.isEmpty()) {
                LikeBatchStatusResult likeResult = userLikeService.batchStatus(
                        new LikeBatchStatusRequest(LikeTargetType.ARTICLE.getCode(), validArticleIds));
                if (likeResult != null && likeResult.getLikedMap() != null) {
                    likedMap = likeResult.getLikedMap();
                }
            }

            for (Long articleId : validArticleIds) {
                List<Map<String, Object>> collectedLists = new ArrayList<>();
                List<ArticleCollectStatusVO> statuses = collectionListService.getArticleCollectStatus(articleId);
                if (statuses != null) {
                    for (ArticleCollectStatusVO status : statuses) {
                        if (!Boolean.TRUE.equals(status.getIsCollected())) {
                            continue;
                        }
                        Map<String, Object> listInfo = new LinkedHashMap<>();
                        listInfo.put("listId", status.getListId());
                        listInfo.put("listName", status.getListName());
                        listInfo.put("isDefault", Integer.valueOf(1).equals(status.getIsDefault()));
                        listInfo.put("isPublic", Integer.valueOf(1).equals(status.getIsPublic()));
                        collectedLists.add(listInfo);
                    }
                }
                RepostState repostState = repostService.getRepostStateForUser(context.getUserId(), articleId);

                Map<String, Object> state = new LinkedHashMap<>();
                state.put("articleId", articleId);
                state.put("liked", Boolean.TRUE.equals(likedMap.get(String.valueOf(articleId))));
                state.put("collected", !collectedLists.isEmpty());
                state.put("collectedLists", collectedLists);
                state.put("reposted", repostState != null && Boolean.TRUE.equals(repostState.getHasReposted()));
                state.put("repostNote", repostState == null ? null : repostState.getNote());
                articleStates.add(state);
            }
        }

        List<Map<String, Object>> userStates = new ArrayList<>();
        List<Long> notFoundUserIds = new ArrayList<>();
        if (!userIds.isEmpty()) {
            Map<Long, UserBriefDTO> existingUsers = userService.getUsersBriefByIds(Set.copyOf(userIds));
            List<Long> validUserIds = new ArrayList<>();
            for (Long userId : userIds) {
                if (existingUsers == null || !existingUsers.containsKey(userId)) {
                    notFoundUserIds.add(userId);
                } else {
                    validUserIds.add(userId);
                }
            }
            Map<Long, Boolean> followingMap = new HashMap<>();
            if (!validUserIds.isEmpty()) {
                followingMap = userFollowService.getCurrentUserBatchFollowStatus(validUserIds, context.getUserId());
            }
            for (Long userId : validUserIds) {
                Map<String, Object> state = new LinkedHashMap<>();
                state.put("userId", userId);
                state.put("followed", Boolean.TRUE.equals(followingMap.get(userId)));
                userStates.add(state);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("articles", articleStates);
        result.put("notFoundArticleIds", notFoundArticleIds);
        result.put("users", userStates);
        result.put("notFoundUserIds", notFoundUserIds);
        return result;
    }
}
