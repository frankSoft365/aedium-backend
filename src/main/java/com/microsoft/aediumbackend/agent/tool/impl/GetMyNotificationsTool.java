package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTime;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.dto.notification.response.NotificationCursorPage;
import com.microsoft.aediumbackend.model.dto.notification.response.NotificationVO;
import com.microsoft.aediumbackend.model.dto.notification.response.UnreadCountVO;
import com.microsoft.aediumbackend.model.enums.NotificationQueryType;
import com.microsoft.aediumbackend.service.NotificationService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetMyNotificationsTool implements AgentTool {

    private final NotificationService notificationService;

    public GetMyNotificationsTool(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Override
    public String name() {
        return "get_my_notifications";
    }

    @Override
    public String description() {
        return "查询当前用户自己的通知：不传 type 只返回未读数统计；传 type（reply/like/follow）返回该类通知列表（含未读数），支持 cursor 游标翻页。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "type", Map.of("type", "string", "enum", List.of("reply", "like", "follow"),
                                "description", "通知类别：reply=评论/回复，like=点赞，follow=新粉丝；不传只返回未读数"),
                        "cursor", Map.of("type", "string", "description", "上一页返回的 nextCursor，不传表示第一页"),
                        "size", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "返回条数，默认10，最大20")
                )
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long userId = context.getUserId();
        String type = AgentToolArgs.optionalString(arguments, "type");

        Map<String, Object> result = new LinkedHashMap<>();
        UnreadCountVO unreadCount = notificationService.getUnreadCount(userId);
        Map<String, Object> unread = new LinkedHashMap<>();
        if (unreadCount != null) {
            unread.put("replyCount", unreadCount.getReplyCount());
            unread.put("likeCount", unreadCount.getLikeCount());
            unread.put("followCount", unreadCount.getFollowCount());
        }
        result.put("unreadCounts", unread);

        if (type == null || type.isBlank()) {
            return result;
        }

        NotificationQueryType queryType = NotificationQueryType.getEnumByValue(type);
        if (queryType == null) {
            throw new AgentToolException("type 只能是 reply、like 或 follow");
        }
        String cursor = AgentToolArgs.optionalString(arguments, "cursor");
        int size = AgentToolArgs.optionalInt(arguments, "size", 10, 1, 20);
        CursorPageRequest cursorRequest = AgentCursorCodec.toRequest(cursor, size);

        NotificationCursorPage<NotificationVO> page =
                notificationService.getNotificationsByType(userId, cursorRequest, queryType, null);
        List<Map<String, Object>> items = new ArrayList<>();
        if (page != null && page.getItems() != null) {
            for (NotificationVO notification : page.getItems()) {
                if (notification == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", notification.getId());
                item.put("type", notification.getType());
                item.put("actorId", notification.getActorId());
                item.put("actorUsername", notification.getActorUsername());
                item.put("targetType", notification.getTargetType());
                item.put("targetId", notification.getTargetId());
                item.put("isNew", notification.getIsNew() != null && notification.getIsNew() == 1);
                item.put("createTime", AgentTime.format(notification.getCreateTime()));
                items.add(item);
            }
        }
        result.put("items", items);
        boolean hasMore = page != null && page.isHasMore();
        result.put("hasMore", hasMore);
        result.put("nextCursor", hasMore
                ? AgentCursorCodec.encode(page.getNextCursorCreatedAt(), page.getNextCursorId())
                : null);
        return result;
    }
}
