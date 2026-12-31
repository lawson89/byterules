package io.byterules.bootstrap;

/**
 * Security exception thrown when an active ByteRules rule blocks an intercepted operation via
 * {@link InvocationContext#enforce()} or {@link InvocationContext#enforce(String)}.
 */
public class RuleBlockedException extends SecurityException {

    private static final long serialVersionUID = 1L;

    private final String bundleId;
    private final String ruleId;

    /**
     * Constructs a new blocking exception identifying the rule that triggered enforcement.
     *
     * <p>Invoked by {@link InvocationContext#enforce(String)} when the active rule is in
     * {@code BLOCK} mode (or has no metadata bound).
     *
     * @param bundleId the bundle identifier of the blocking rule (may be {@code null})
     * @param ruleId the rule identifier of the blocking rule (may be {@code null})
     * @param message the violation message passed to {@link SecurityException#SecurityException(String)}
     */
    public RuleBlockedException(String bundleId, String ruleId, String message) {
        super(message);
        this.bundleId = bundleId;
        this.ruleId = ruleId;
    }

    /**
     * Returns the bundle identifier of the rule that blocked execution.
     *
     * @return the bundle ID, or {@code null} if unavailable
     */
    public String getBundleId() {
        return bundleId;
    }

    /**
     * Returns the rule identifier of the rule that blocked execution.
     *
     * @return the rule ID, or {@code null} if unavailable
     */
    public String getRuleId() {
        return ruleId;
    }

    /**
     * Returns the qualified rule identifier combining {@code bundleId} and {@code ruleId}.
     *
     * @return {@code "<bundleId>:<ruleId>"} when both are present, whichever single ID is present,
     *     or {@code null} when both are absent
     */
    public String getQualifiedRuleId() {
        return BootstrapStrings.formatQualifiedId(bundleId, ruleId);
    }
}
