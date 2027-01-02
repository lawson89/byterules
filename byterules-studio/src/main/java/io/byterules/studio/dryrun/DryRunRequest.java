package io.byterules.studio.dryrun;

import io.byterules.agent.config.RuleWhen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Synthetic invocation request for testing a compiled rule in-process.
 */
public final class DryRunRequest {

    /** Default per-execution timeout in milliseconds. */
    public static final long DEFAULT_TIMEOUT_MILLIS = 5000L;

    private final Path bundlePath;
    private final String qualifiedRuleId;
    private final boolean testModeEnabled;
    private final RuleWhen phase;
    private final String signature;
    private final List<TypedValueSpec> arguments;
    private final TypedValueSpec returnValue;
    private final String user;
    private final Map<String, TypedValueSpec> contextAttributes;
    private final long timeoutMillis;

    /**
     * Creates a synthetic dry-run request.
     *
     * @param bundlePath bundle directory or manifest path
     * @param qualifiedRuleId qualified {@code bundleId:ruleId} identifier
     * @param testModeEnabled whether test-mode rules are enabled
     * @param phase execution phase (defaults to {@link RuleWhen#ENTRY} when {@code null})
     * @param signature synthetic method signature
     * @param arguments synthetic invocation arguments
     * @param returnValue synthetic return value for exit-phase runs
     * @param user optional synthetic principal/user name
     * @param contextAttributes optional initial {@link io.byterules.bootstrap.RuleContext} attributes
     * @param timeoutMillis execution timeout in ms (non-positive uses {@link #DEFAULT_TIMEOUT_MILLIS})
     */
    public DryRunRequest(
            Path bundlePath,
            String qualifiedRuleId,
            boolean testModeEnabled,
            RuleWhen phase,
            String signature,
            List<TypedValueSpec> arguments,
            TypedValueSpec returnValue,
            String user,
            Map<String, TypedValueSpec> contextAttributes,
            long timeoutMillis) {
        this.bundlePath = bundlePath;
        this.qualifiedRuleId = qualifiedRuleId;
        this.testModeEnabled = testModeEnabled;
        if (phase == null) {
            this.phase = RuleWhen.ENTRY;
        } else {
            this.phase = phase;
        }
        if (signature == null) {
            this.signature = "";
        } else {
            this.signature = signature;
        }
        if (arguments == null || arguments.isEmpty()) {
            this.arguments = Collections.emptyList();
        } else {
            this.arguments = Collections.unmodifiableList(new ArrayList<>(arguments));
        }
        if (returnValue == null) {
            this.returnValue = TypedValueSpec.of(TypedValueSpec.ValueType.NULL, "");
        } else {
            this.returnValue = returnValue;
        }
        this.user = user;
        if (contextAttributes == null || contextAttributes.isEmpty()) {
            this.contextAttributes = Collections.emptyMap();
        } else {
            this.contextAttributes = Collections.unmodifiableMap(new LinkedHashMap<>(contextAttributes));
        }
        if (timeoutMillis <= 0L) {
            this.timeoutMillis = DEFAULT_TIMEOUT_MILLIS;
        } else {
            this.timeoutMillis = timeoutMillis;
        }
    }

    /** Returns the bundle directory or manifest path. */
    public Path getBundlePath() {
        return bundlePath;
    }

    /** Returns the qualified rule ID ({@code bundleId:ruleId}). */
    public String getQualifiedRuleId() {
        return qualifiedRuleId;
    }

    /** Returns {@code true} if test-mode rules are enabled. */
    public boolean isTestModeEnabled() {
        return testModeEnabled;
    }

    /** Returns the simulated execution phase. */
    public RuleWhen getPhase() {
        return phase;
    }

    /** Returns the synthetic method signature. */
    public String getSignature() {
        return signature;
    }

    /** Returns the unmodifiable list of synthetic invocation arguments. */
    public List<TypedValueSpec> getArguments() {
        return arguments;
    }

    /** Returns the synthetic return value specification. */
    public TypedValueSpec getReturnValue() {
        return returnValue;
    }

    /** Returns the synthetic principal/user name, or {@code null}. */
    public String getUser() {
        return user;
    }

    /** Returns the unmodifiable map of initial context attributes. */
    public Map<String, TypedValueSpec> getContextAttributes() {
        return contextAttributes;
    }

    /** Returns the execution timeout in milliseconds. */
    public long getTimeoutMillis() {
        return timeoutMillis;
    }
}
