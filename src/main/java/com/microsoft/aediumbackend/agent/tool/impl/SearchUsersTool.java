package com.microsoft.aediumbackend.agent.tool.impl;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;
import com.microsoft.aediumbackend.agent.dto.AgentUserRow;
import com.microsoft.aediumbackend.agent.mapper.AgentUserMapper;
import com.microsoft.aediumbackend.agent.tool.AgentTool;
import com.microsoft.aediumbackend.agent.tool.AgentToolArgs;
import com.microsoft.aediumbackend.agent.tool.model.AgentUserSummary;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class SearchUsersTool implements AgentTool {

    private final AgentUserMapper agentUserMapper;

    public SearchUsersTool(AgentUserMapper agentUserMapper) {
        this.agentUserMapper = agentUserMapper;
    }

    @Override
    public String name() {
        return "search_users";
    }

    @Override
    public String description() {
        return "按用户名关键词模糊搜索用户，返回脱敏后的用户列表（userId、用户名、头像）。";
    }

    @Override
    public Map<String, Object> parameters() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "username", Map.of("type", "string", "description", "用户名关键词"),
                        "limit", Map.of("type", "integer", "minimum", 1, "maximum", 20, "description", "最多返回条数，默认10，最大20")
                ),
                "required", List.of("username")
        );
    }

    @Override
    public Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        String username = AgentToolArgs.requireNonBlankString(arguments, "username");
        if (username.length() > 50) {
            throw new IllegalArgumentException("参数 username 过长");
        }
        int limit = AgentToolArgs.optionalInt(arguments, "limit", 10, 1, 20);
        List<AgentUserRow> rows = agentUserMapper.searchUsers(username, limit);
        List<AgentUserSummary> items = new ArrayList<>();
        if (rows != null) {
            for (AgentUserRow row : rows) {
                if (row == null || row.getId() == null) {
                    continue;
                }
                items.add(new AgentUserSummary(row.getId(), row.getUsername(), row.getAvatar()));
                context.addUserRef(row.getId(), row.getUsername());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", items);
        result.put("total", items.size());
        return result;
    }
}
