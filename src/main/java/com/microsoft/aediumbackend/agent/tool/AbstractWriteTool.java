package com.microsoft.aediumbackend.agent.tool;

import com.microsoft.aediumbackend.agent.context.AgentTurnContext;

import java.util.Map;

/**
 * 写工具基类：对话编排只调用 prepare 生成待确认提案，绝不执行写操作；
 * 真正的执行只在用户 HTTP confirm 后由 AgentActionService 调 executeConfirmed。
 */
public abstract class AbstractWriteTool implements AgentTool {

    /**
     * 参数快照：值只允许 Long/Integer/String，保证 JSON 存取后类型稳定。
     */
    public abstract AgentActionDraft prepare(AgentTurnContext context, Map<String, Object> arguments);

    /**
     * 确认执行：使用服务端保存的参数快照调用既有服务，返回执行结果摘要。
     */
    public abstract Map<String, Object> executeConfirmed(Long userId, Map<String, Object> params);

    /**
     * 用户确认时是否允许编辑内容（仅 create_comment 为 true）。
     */
    public boolean editable() {
        return false;
    }

    @Override
    public final Object execute(AgentTurnContext context, Map<String, Object> arguments) {
        throw new AgentToolException("写操作不能直接执行，必须由用户确认后生效");
    }
}
