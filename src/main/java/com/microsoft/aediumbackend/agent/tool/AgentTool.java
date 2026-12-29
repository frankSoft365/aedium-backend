package com.microsoft.aediumbackend.agent.tool;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;

import java.util.Map;

public interface AgentTool {
    String name();

    String description();

    Map<String, Object> parameters();

    Object execute(AgentTurnContext context, Map<String, Object> arguments);
}
