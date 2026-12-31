package io.byterules.agent.config;

import io.byterules.bootstrap.RuleMetadata;

import java.util.Objects;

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

    public String getBundleId() {
        return bundleId;
    }

    public String getId() {
        return id;
    }

    public String getQualifiedId() {
        return bundleId + ":" + id;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public TargetMatcherSpec getTarget() {
        return target;
    }

    public RuleWhen getWhen() {
        return when;
    }

    public RuleMode getMode() {
        return mode;
    }

    public RuleAction getAction() {
        return action;
    }

    public String getMessage() {
        return message;
    }

    public String getEffectiveMessage() {
        if (message != null) {
            return message;
        }
        return "Rule violation: " + getQualifiedId();
    }

    public HandlerSource getHandlerSource() {
        return handlerSource;
    }

    public RuleMetadata toRuleMetadata() {
        return new RuleMetadata(bundleId, id, action.name(), message);
    }
}