package com.microsoft.aediumbackend.agent.tool;

import java.util.Map;

/**
 * 写工具提案产物：参数快照 + 人类可读摘要，确认前不落库执行。
 */
public record AgentActionDraft(Map<String, Object> params, String previewSummary, boolean editable) {
}
