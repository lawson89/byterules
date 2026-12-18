package io.byterules.bootstrap;

/**
 * Exception thrown when an active ByteRules rule blocks an operation.
 */
public class RuleBlockedException extends SecurityException {

    private static final long serialVersionUID = 1L;

    private final String bundleId;
    private final String ruleId;

    public RuleBlockedException(String bundleId, String ruleId, String message) {
        super(message);
        this.bundleId = bundleId;
        this.ruleId = ruleId;
    }

    public String getBundleId() {
        return bundleId;
    }

    public String getRuleId() {
        return ruleId;
    }

    public String getQualifiedRuleId() {
        return BootstrapStrings.formatQualifiedId(bundleId, ruleId);
    }
}
