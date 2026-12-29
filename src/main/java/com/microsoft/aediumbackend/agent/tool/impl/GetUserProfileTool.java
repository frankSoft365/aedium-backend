package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.tool.AgentTime;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.AgentToolException;
import com.microsoft.aediumbackend.agent.dto.AgentUserProfileRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class GetUserProfileTool implements AgentTool {

    private final AgentUserMapper agentUserMapper;

    public GetUserProfileTool(AgentUserMapper agentUserMapper) {
        this.agentUserMapper = agentUserMapper;
    }

    @Override
    public String name() {
        return "get_user_profile";
    }

    @Override
    public String description() {
        return "查询用户公开主页信息：用户名、头像、简介（bio）、关于（about）、粉丝数、关注数与加入时间。不返回邮箱等敏感信息。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "userId", Map.of("type", "integer", "description", "用户 ID")
                ),
                "required", List.of("userId")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        Long userId = AgentToolArgs.requirePositiveLong(arguments, "userId");
        AgentUserProfileRow row = agentUserMapper.findPublicProfile(userId);
        if (row == null) {
            throw new AgentToolException("用户不存在");
        }
        context.addUserRef(row.getId(), row.getUsername());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("userId", row.getId());
        result.put("username", row.getUsername());
        result.put("avatar", row.getAvatar());
        result.put("bio", AgentTime.truncate(row.getBio() == null ? "" : row.getBio(), 1000));
        result.put("about", AgentTime.truncate(row.getAbout() == null ? "" : row.getAbout(), 2000));
        result.put("followerCount", row.getFollowerCount());
        result.put("followingCount", row.getFollowingCount());
        result.put("memberSince", AgentTime.format(row.getMemberSince()));
        return result;
    }
}
