package com.microsoft.aediumbackend.agent.context;

import com.microsoft.aediumbackend.utils.CurrentHold;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentUserContextTest {

    @BeforeEach
    void setUp() {
        CurrentHold.removeId();
    }

    @AfterEach
    void tearDown() {
        CurrentHold.removeId();
    }

    @Test
    void callAsBindsUserAndCleansUpAfter() {
        assertEquals(42L, AgentUserContext.callAs(42L, CurrentHold::getCurrentId));
        assertNull(CurrentHold.getCurrentId());
    }

    @Test
    void callAsRestoresPreviousUser() {
        CurrentHold.setCurrentId(7L);

        Long inside = AgentUserContext.callAs(42L, CurrentHold::getCurrentId);

        assertEquals(42L, inside);
        assertEquals(7L, CurrentHold.getCurrentId());
    }

    @Test
    void callAsCleansUpWhenActionThrows() {
        assertThrows(IllegalStateException.class, () -> AgentUserContext.callAs(42L, () -> {
            assertEquals(42L, CurrentHold.getCurrentId());
            throw new IllegalStateException("boom");
        }));
        assertNull(CurrentHold.getCurrentId());
    }

    @Test
    void runAsWorksOnWorkerThreadWithoutLeaking() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Long> inside = executor.submit(() -> AgentUserContext.callAs(99L, CurrentHold::getCurrentId));
            assertEquals(99L, inside.get(5, TimeUnit.SECONDS));

            Future<Long> after = executor.submit(CurrentHold::getCurrentId);
            assertNull(after.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }
}
