package io.byterules.studio.dryrun;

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

    public static final long DEFAULT_TIMEOUT_MILLIS = 5000L;

    private final Path bundlePath;
    private final String qualifiedRuleId;
    private final boolean testModeEnabled;
    private final DryRunPhase phase;
    private final String signature;
    private final List<TypedValueSpec> arguments;
    private final TypedValueSpec returnValue;
    private final String user;
    private final Map<String, TypedValueSpec> contextAttributes;
    private final long timeoutMillis;

    public DryRunRequest(
            Path bundlePath,
            String qualifiedRuleId,
            boolean testModeEnabled,
            DryRunPhase phase,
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
            this.phase = DryRunPhase.ENTRY;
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

    public Path getBundlePath() {
        return bundlePath;
    }

    public String getQualifiedRuleId() {
        return qualifiedRuleId;
    }

    public boolean isTestModeEnabled() {
        return testModeEnabled;
    }

    public DryRunPhase getPhase() {
        return phase;
    }

    public String getSignature() {
        return signature;
    }

    public List<TypedValueSpec> getArguments() {
        return arguments;
    }

    public TypedValueSpec getReturnValue() {
        return returnValue;
    }

    public String getUser() {
        return user;
    }

    public Map<String, TypedValueSpec> getContextAttributes() {
        return contextAttributes;
    }

    public long getTimeoutMillis() {
        return timeoutMillis;
    }
}
