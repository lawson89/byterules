package io.byterules.agent.config;

import io.byterules.bootstrap.RuleMetadata;

import java.util.Objects;

/**
 * Immutable definition of a single rule parsed from a {@code [[rules]]} table in {@code bundle.toml}.
 */
public final class RuleDefinition {

    private final String bundleId;
    private final String id;
    private final boolean enabled;
    private final TargetMatcherSpec target;
    private final RuleWhen when;
    private final RuleMode mode;
    private final RuleAction action;
    private final String message;
    private final HandlerSource handlerSource;

    /**
     * Creates an immutable rule definition.
     *
     * @param bundleId owning bundle ID
     * @param id rule ID unique within the bundle
     * @param enabled whether the rule is enabled
     * @param target target class/method matcher specification
     * @param when interception phase ({@link RuleWhen#ENTRY}, {@link RuleWhen#EXIT}, or {@link RuleWhen#BOTH})
     * @param mode rule mode ({@link RuleMode#SECURITY} or {@link RuleMode#TEST})
     * @param action enforcement action ({@link RuleAction})
     * @param message optional violation/audit message
     * @param handlerSource handler implementation source descriptor
     */
    public RuleDefinition(
            String bundleId,
            String id,
            boolean enabled,
            TargetMatcherSpec target,
            RuleWhen when,
            RuleMode mode,
            RuleAction action,
            String message,
            HandlerSource handlerSource) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            throw new IllegalArgumentException("Bundle id must not be blank");
        }
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Rule id must not be blank");
        }
        this.bundleId = bundleId.trim();
        this.id = id.trim();
        this.enabled = enabled;
        this.target = Objects.requireNonNull(target, "target must not be null");
        this.when = Objects.requireNonNull(when, "when must not be null");
        this.mode = Objects.requireNonNull(mode, "mode must not be null");
        this.action = Objects.requireNonNull(action, "action must not be null");
        if (message != null && !message.trim().isEmpty()) {
            this.message = message;
        } else {
            this.message = null;
        }
        this.handlerSource = Objects.requireNonNull(handlerSource, "handlerSource must not be null");
    }

    /** Returns the owning bundle identifier. */
    public String getBundleId() {
        return bundleId;
    }

    /** Returns the rule identifier unique within its bundle. */
    public String getId() {
        return id;
    }

    /** Returns the qualified rule identifier in {@code bundleId:ruleId} form. */
    public String getQualifiedId() {
        return bundleId + ":" + id;
    }

    /** Returns {@code true} if the rule is enabled. */
    public boolean isEnabled() {
        return enabled;
    }

    /** Returns the target matcher specification for this rule. */
    public TargetMatcherSpec getTarget() {
        return target;
    }

    /** Returns the interception phase for this rule. */
    public RuleWhen getWhen() {
        return when;
    }

    /** Returns the rule mode. */
    public RuleMode getMode() {
        return mode;
    }

    /** Returns the enforcement action. */
    public RuleAction getAction() {
        return action;
    }

    /** Returns the configured message, or {@code null} if omitted. */
    public String getMessage() {
        return message;
    }

    /** Returns the configured message when present, otherwise a default message containing {@link #getQualifiedId()}. */
    public String getEffectiveMessage() {
        if (message != null) {
            return message;
        }
        return "Rule violation: " + getQualifiedId();
    }

    /** Returns the handler implementation source descriptor. */
    public HandlerSource getHandlerSource() {
        return handlerSource;
    }

    /** Converts this definition into bootstrap {@link RuleMetadata}. */
    public RuleMetadata toRuleMetadata() {
        return new RuleMetadata(bundleId, id, action.name(), message);
    }
}