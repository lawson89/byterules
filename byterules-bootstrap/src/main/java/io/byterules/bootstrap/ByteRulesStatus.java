package io.byterules.bootstrap;

import java.util.concurrent.atomic.AtomicReference;

public final class ByteRulesStatus {

    public static final String ACTIVE_SYSTEM_PROPERTY = "byterules.agent.active";

    private static final AtomicReference<AgentStatus> CURRENT =
            new AtomicReference<>(AgentStatus.inactive());

    private ByteRulesStatus() {
    }

    public static AgentStatus current() {
        return CURRENT.get();
    }

    public static boolean isActive() {
        return CURRENT.get().isActive();
    }

    public static void update(AgentStatus status) {
        if (status == null) {
            CURRENT.set(AgentStatus.inactive());
            return;
        }
        CURRENT.set(status);
    }

    public static void reset() {
        CURRENT.set(AgentStatus.inactive());
    }
}
