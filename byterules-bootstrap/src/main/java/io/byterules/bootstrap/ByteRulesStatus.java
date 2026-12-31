package io.byterules.bootstrap;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Lock-free holder for the JVM-wide {@link AgentStatus} snapshot published by the ByteRules agent.
 *
 * <p>Host applications, health checks, and embedded UIs can read {@link #current()} or
 * {@link #isActive()} directly from the bootstrap classpath without depending on the agent
 * implementation module.
 */
public final class ByteRulesStatus {

    /**
     * System property name ({@code "byterules.agent.active"}) set to indicate whether the
     * ByteRules agent is attached and active in the JVM.
     */
    public static final String ACTIVE_SYSTEM_PROPERTY = "byterules.agent.active";

    private static final AtomicReference<AgentStatus> CURRENT =
            new AtomicReference<>(AgentStatus.inactive());

    private ByteRulesStatus() {
    }

    /**
     * Returns the latest published {@link AgentStatus} snapshot.
     *
     * <p>Lock-free read backed by an {@link AtomicReference}. Called by host applications, status
     * endpoints, and tests.
     *
     * @return the current {@link AgentStatus}; never {@code null} (defaults to
     *     {@link AgentStatus#inactive()})
     */
    public static AgentStatus current() {
        return CURRENT.get();
    }

    /**
     * Reports whether the current {@link AgentStatus} indicates an active agent.
     *
     * <p>Shorthand for {@code current().isActive()}.
     *
     * @return {@code true} if the agent is active; {@code false} otherwise
     */
    public static boolean isActive() {
        return CURRENT.get().isActive();
    }

    /**
     * Publishes a new {@link AgentStatus} snapshot atomically.
     *
     * <p>Called by the agent lifecycle (such as {@code DynamicRuleManager} and
     * {@code ByteRulesAgent}) on startup, reload, failure, and shutdown.
     *
     * @param status the new status snapshot; {@code null} resets to
     *     {@link AgentStatus#inactive()}
     */
    public static void update(AgentStatus status) {
        if (status == null) {
            CURRENT.set(AgentStatus.inactive());
            return;
        }
        CURRENT.set(status);
    }

    /**
     * Resets the published status to {@link AgentStatus#inactive()}.
     *
     * <p>Called during agent shutdown or test teardown.
     */
    public static void reset() {
        CURRENT.set(AgentStatus.inactive());
    }
}
