package com.microsoft.aediumbackend.agent.tool.write;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AbstractWriteTool;
import com.microsoft.aediumbackend.agent.tool.AgentActionDraft;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.model.dto.follow.FollowActionRequest;
import com.microsoft.aediumbackend.service.UserFollowService;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class UnfollowUserWriteTool extends AbstractWriteTool {

    private final UserFollowService userFollowService;
    private final AgentUserMapper agentUserMapper;

    public UnfollowUserWriteTool(UserFollowService userFollowService, AgentUserMapper agentUserMapper) {
        this.userFollowService = userFollowService;
        this.agentUserMapper = agentUserMapper;
    }

    @Override
    public String name() {
        return "unfollow_user";
    }

    @Override
    public String description() {
        return "取消关注某个用户。只会生成待确认动作，用户确认后才执行。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "targetUserId", Map.of("type", "integer", "description", "要取消关注的用户 ID")
                ),
                "required", List.of("targetUserId")
        );
    }

    @Override
    public AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments) {
        Long targetUserId = AgentToolArgs.requirePositiveLong(arguments, "targetUserId");
        if (targetUserId.equals(context.getUserId())) {
            throw new AgentToolException("不能取关自己");
        }
        AgentUserProfileRow target = agentUserMapper.findPublicProfile(targetUserId);
        if (target == null) {
            throw new AgentToolException("用户不存在");
        }
        if (!isFollowing(context.getUserId(), targetUserId)) {
            throw new AgentToolException("尚未关注「" + target.getUsername() + "」，无需取关");
        }

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("targetUserId", targetUserId);
        return new AgentActionDraft(params, "取消关注用户「" + target.getUsername() + "」", false);
    }

    @Override
    public Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params) {
        Long targetUserId = WriteToolSupport.paramLong(params, "targetUserId");
        userFollowService.handleAction(new FollowActionRequest(targetUserId, 2));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("action", "unfollow");
        result.put("targetUserId", targetUserId);
        return result;
    }

    private boolean isFollowing(Long userId, Long targetUserId) {
        Map<Long, Boolean> status = userFollowService.getCurrentUserBatchFollowStatus(List.of(targetUserId), userId);
        return status != null && Boolean.TRUE.equals(status.get(targetUserId));
    }
}
