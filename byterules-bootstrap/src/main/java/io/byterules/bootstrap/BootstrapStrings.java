package io.byterules.bootstrap;

final class BootstrapStrings {

    private BootstrapStrings() {
    }

    static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    static String formatQualifiedId(String bundleId, String ruleId) {
        if (bundleId != null && ruleId != null) {
            return bundleId + ":" + ruleId;
        }
        if (ruleId != null) {
            return ruleId;
        }
        return bundleId;
    }
}
