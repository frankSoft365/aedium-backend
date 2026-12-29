package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTime;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.dto.activity.request.UserActivitiesQuery;
import com.microsoft.aediumbackend.model.dto.activity.response.Post;
import com.microsoft.aediumbackend.model.dto.activity.response.UserActivity;
import com.microsoft.aediumbackend.model.enums.ActivityType;
import com.microsoft.aediumbackend.service.activity.ActivityService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetMyActivitiesTool implements AgentTool {

    private final ActivityService activityService;

    public GetMyActivitiesTool(ActivityService activityService) {
        this.activityService = activityService;
    }

    @Override
    public String name() {
        return "get_my_activities";
    }

    @Override
    public String description() {
        return "查询当前用户自己的动态（点赞过的文章 POST_CLAPPED、发表过的评论 RESPONSE_CREATED），支持按类型过滤与 cursor 游标翻页。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "activityTypes", Map.of(
                                "type", "array",
                                "items", Map.of("type", "string", "enum",
                                        List.of(ActivityType.POST_CLAPPED.getValue(), ActivityType.RESPONSE_CREATED.getValue())),
                                "description", "动态类型过滤，1~2 个；不传表示两种都查"),
                        "cursor", Map.of("type", "string", "description", "上一页返回的 nextCursor，不传表示第一页"),
                        "size", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "返回条数，默认10，最大20")
                )
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        List<String> activityTypes = parseActivityTypes(arguments.get("activityTypes"));
        String cursor = AgentToolArgs.optionalString(arguments, "cursor");
        int size = AgentToolArgs.optionalInt(arguments, "size", 10, 1, 20);
        CursorPageRequest cursorRequest = AgentCursorCodec.toRequest(cursor, size);

        UserActivitiesQuery query = new UserActivitiesQuery();
        query.setUserId(context.getUserId());
        query.setActivityTypes(activityTypes);
        query.setLastCreatedAt(cursorRequest.getLastCreatedAt());
        query.setLastId(cursorRequest.getLastId());
        query.setSize(size);

        CursorPage<UserActivity> page = activityService.getUserActivityList(query);
        List<Map<String, Object>> items = new ArrayList<>();
        if (page.getItems() != null) {
            for (UserActivity activity : page.getItems()) {
                if (activity == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("activityId", activity.getActivityId());
                item.put("activityType", activity.getActivityType());
                item.put("occurredAt", AgentTime.format(activity.getOccurredAt()));
                item.put("article", toPostBrief(activity.getPost()));
                if (activity.getResponsePost() != null) {
                    item.put("response", toResponseBrief(activity.getResponsePost()));
                }
                items.add(item);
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

    private List<String> parseActivityTypes(Object raw) {
        if (raw == null) {
            return List.of(ActivityType.POST_CLAPPED.getValue(), ActivityType.RESPONSE_CREATED.getValue());
        }
        if (!(raw instanceof List<?> list) || list.isEmpty() || list.size() > 2) {
            throw new AgentToolException("activityTypes 只能是 1~2 个类型");
        }
        List<String> types = new ArrayList<>();
        for (Object element : list) {
            String value = element == null ? null : String.valueOf(element);
            if (ActivityType.getEnumByValue(value) == null) {
                throw new AgentToolException("activityTypes 只能是 POST_CLAPPED 或 RESPONSE_CREATED");
            }
            if (!types.contains(value)) {
                types.add(value);
            }
        }
        return types;
    }

    private Map<String, Object> toPostBrief(Post post) {
        if (post == null) {
            return null;
        }
        Map<String, Object> brief = new LinkedHashMap<>();
        brief.put("articleId", post.getId());
        brief.put("title", post.getTitle());
        brief.put("authorName", post.getCreator() == null ? null : post.getCreator().getUsername());
        brief.put("likeCount", post.getClapCount());
        brief.put("commentCount", post.getResponseCount());
        return brief;
    }

    private Map<String, Object> toResponseBrief(Post responsePost) {
        Map<String, Object> brief = new LinkedHashMap<>();
        brief.put("id", responsePost.getId());
        if (responsePost.getContent() != null) {
            brief.put("content", AgentTime.truncate(responsePost.getContent(), 200));
        }
        return brief;
    }
}
