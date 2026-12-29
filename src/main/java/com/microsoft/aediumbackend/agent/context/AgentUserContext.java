package com.microsoft.aediumbackend.agent.context;

import com.microsoft.aediumbackend.utils.CurrentHold;

import java.util.function.Supplier;

/**
 * 在 Agent 工作线程中绑定/清理 CurrentHold，保证既有 Service 能取到当前用户身份
 */
public final class AgentUserContext {

    private AgentUserContext() {
    }

    public static <T> T callAs(Long userId, Supplier<T> action) {
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        Long previous = CurrentHold.getCurrentId();
        CurrentHold.setCurrentId(userId);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                CurrentHold.removeId();
            } else {
                CurrentHold.setCurrentId(previous);
            }
        }
    }

    public static void runAs(Long userId, Runnable action) {
        callAs(userId, () -> {
            action.run();
            return null;
        });
    }
}
