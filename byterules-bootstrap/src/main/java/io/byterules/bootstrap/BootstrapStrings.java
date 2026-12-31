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

    static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return value.trim();
    }

    static int requireNonNegativeInt(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative: " + value);
        }
        return value;
    }

    static long requireNonNegativeLong(long value, String fieldName) {
        if (value < 0L) {
            throw new IllegalArgumentException(fieldName + " must not be negative: " + value);
        }
        return value;
    }
}
