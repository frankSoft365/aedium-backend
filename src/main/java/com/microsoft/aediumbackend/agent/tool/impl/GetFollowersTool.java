package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentCursorCodec;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.model.AgentUserSummary;
import com.microsoft.aediumbackend.commen.CursorPage;
import com.microsoft.aediumbackend.commen.CursorPageRequest;
import com.microsoft.aediumbackend.model.vo.UserVO;
import com.microsoft.aediumbackend.service.UserFollowService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetFollowersTool implements AgentTool {

    private final UserFollowService userFollowService;

    public GetFollowersTool(UserFollowService userFollowService) {
        this.userFollowService = userFollowService;
    }

    @Override
    public String name() {
        return "get_followers";
    }

    @Override
    public String description() {
        return "查询指定用户（不传 userId 时默认当前用户）的粉丝列表，按关注时间倒序，支持 cursor 游标翻页，返回脱敏用户信息。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "userId", Map.of("type", "integer", "description", "目标用户 ID，不传默认当前登录用户"),
                        "cursor", Map.of("type", "string", "description", "上一页返回的 nextCursor，不传表示第一页"),
                        "size", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "返回条数，默认10，最大20")
                )
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long userId = AgentToolArgs.optionalPositiveLong(arguments, "userId");
        if (userId == null) {
            userId = context.getUserId();
        }
        String cursor = AgentToolArgs.optionalString(arguments, "cursor");
        int size = AgentToolArgs.optionalInt(arguments, "size", 10, 1, 20);
        CursorPageRequest request = AgentCursorCodec.toRequest(cursor, size);

        CursorPage<UserVO> page = userFollowService.getFollowers(userId, request);
        List<AgentUserSummary> items = new ArrayList<>();
        if (page.getItems() != null) {
            for (UserVO user : page.getItems()) {
                if (user == null || user.getId() == null) {
                    continue;
                }
                items.add(new AgentUserSummary(user.getId(), user.getUsername(), user.getImage()));
                context.addUserRef(user.getId(), user.getUsername());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", userId);
        result.put("items", items);
        result.put("hasMore", page.isHasMore());
        result.put("nextCursor", page.isHasMore()
                ? AgentCursorCodec.encode(page.getNextCursorCreatedAt(), page.getNextCursorId())
                : null);
        return result;
    }
}
