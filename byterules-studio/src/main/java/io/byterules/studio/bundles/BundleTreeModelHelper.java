package io.byterules.studio.bundles;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.studio.authoring.DiagnosticParser;
import io.byterules.studio.authoring.ValidationDiagnostic;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure headless helpers for filtering, formatting, and aggregating bundle tree and workspace status data.
 */
public final class BundleTreeModelHelper {

    private BundleTreeModelHelper() {
    }

    /** Returns {@code true} if the bundle metadata or error text matches {@code query}. */
    public static boolean matchesBundleHeader(BundleEntry entry, String query) {
        String normalized = normalizeQuery(query);
        if (normalized.isEmpty()) {
            return true;
        }
        if (entry == null) {
            return false;
        }
        if (containsNormalized(entry.getDisplayName(), normalized)) {
            return true;
        }
        if (containsNormalized(entry.getErrorMessage(), normalized)) {
            return true;
        }
        if (entry.getSourcePath() != null && containsNormalized(entry.getSourcePath().toString(), normalized)) {
            return true;
        }
        RuleBundle bundle = entry.getBundle();
        if (bundle != null) {
            BundleMetadata metadata = bundle.getMetadata();
            if (metadata != null) {
                if (containsNormalized(metadata.getId(), normalized)
                        || containsNormalized(metadata.getName(), normalized)
                        || containsNormalized(metadata.getVersion(), normalized)
                        || containsNormalized(metadata.getDescription(), normalized)
                        || containsNormalized(metadata.getCategory(), normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns {@code true} if the bundle header or any active/skipped rule matches {@code query}. */
    public static boolean matchesBundleFilter(BundleEntry entry, String query) {
        String normalized = normalizeQuery(query);
        if (normalized.isEmpty()) {
            return true;
        }
        if (entry == null) {
            return false;
        }
        if (matchesBundleHeader(entry, normalized)) {
            return true;
        }
        RuleBundle bundle = entry.getBundle();
        if (bundle != null) {
            for (RuleDefinition rule : bundle.getRules()) {
                if (matchesRuleFilter(rule, normalized)) {
                    return true;
                }
            }
            for (RuleDefinition skipped : bundle.getSkippedRules()) {
                if (matchesRuleFilter(skipped, normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns {@code true} if a rule's ID, message, action, mode, or phase matches {@code query}. */
    public static boolean matchesRuleFilter(RuleDefinition rule, String query) {
        String normalized = normalizeQuery(query);
        if (normalized.isEmpty()) {
            return true;
        }
        if (rule == null) {
            return false;
        }
        if (containsNormalized(rule.getId(), normalized)
                || containsNormalized(rule.getQualifiedId(), normalized)
                || containsNormalized(rule.getBundleId(), normalized)
                || containsNormalized(rule.getEffectiveMessage(), normalized)) {
            return true;
        }
        if (rule.getAction() != null && containsNormalized(rule.getAction().name(), normalized)) {
            return true;
        }
        if (rule.getMode() != null && containsNormalized(rule.getMode().name(), normalized)) {
            return true;
        }
        if (rule.getWhen() != null && containsNormalized(rule.getWhen().name(), normalized)) {
            return true;
        }
        return false;
    }

    /** Formats a compact summary of active and skipped test rule counts for a bundle. */
    public static String formatRuleCountSummary(RuleBundle bundle) {
        if (bundle == null) {
            return "0 rules";
        }
        int activeCount = bundle.getRules().size();
        int skippedCount = bundle.getSkippedRules().size();
        if (skippedCount > 0) {
            return activeCount + " active, " + skippedCount + " test skipped";
        }
        if (activeCount == 1) {
            return "1 rule";
        }
        return activeCount + " rules";
    }

    /** Counts all rules skipped due to inactive test mode across the snapshot. */
    public static int countSkippedTestRules(BundleWorkspaceSnapshot snapshot) {
        if (snapshot == null) {
            return 0;
        }
        int skipped = 0;
        for (BundleEntry entry : snapshot.getEntries()) {
            if (entry != null && entry.getBundle() != null) {
                skipped += entry.getBundle().getSkippedRules().size();
            }
        }
        return skipped;
    }

    /** Formats the status-bar summary describing overall workspace validity and rule counts. */
    public static String formatWorkspaceStatusSummary(BundleWorkspaceSnapshot snapshot) {
        if (snapshot == null) {
            return "No bundles loaded";
        }
        int skippedCount = countSkippedTestRules(snapshot);
        if (snapshot.isOverallValid()) {
            StringBuilder sb = new StringBuilder();
            sb.append("Valid: ").append(snapshot.getEnabledBundleCount());
            if (snapshot.getEnabledBundleCount() == 1) {
                sb.append(" enabled bundle, ");
            } else {
                sb.append(" enabled bundles, ");
            }
            sb.append(snapshot.getTotalCompiledRules());
            if (snapshot.getTotalCompiledRules() == 1) {
                sb.append(" compiled rule");
            } else {
                sb.append(" compiled rules");
            }
            if (skippedCount > 0) {
                sb.append(" (").append(skippedCount).append(" test skipped)");
            }
            return sb.toString();
        }
        List<ValidationDiagnostic> diagnostics = collectDiagnostics(snapshot);
        if (diagnostics.size() == 1) {
            return "Validation failed: 1 issue";
        }
        if (!diagnostics.isEmpty()) {
            return "Validation failed: " + diagnostics.size() + " issues";
        }
        String err = snapshot.getOverallErrorMessage();
        if (err != null && !err.trim().isEmpty()) {
            return "Validation failed: " + err.trim();
        }
        return "Validation failed";
    }

    /** Aggregates parsed {@link ValidationDiagnostic} items from all invalid entries in {@code snapshot}. */
    public static List<ValidationDiagnostic> collectDiagnostics(BundleWorkspaceSnapshot snapshot) {
        List<ValidationDiagnostic> all = new ArrayList<>();
        if (snapshot == null) {
            return all;
        }
        Path firstManifest = null;
        for (BundleEntry entry : snapshot.getEntries()) {
            if (entry == null) {
                continue;
            }
            if (firstManifest == null && entry.getManifestPath() != null) {
                firstManifest = entry.getManifestPath();
            }
            if (!entry.isValid() && entry.getErrorMessage() != null && !entry.getErrorMessage().trim().isEmpty()) {
                Path fallbackPath = entry.getManifestPath();
                if (fallbackPath == null) {
                    fallbackPath = entry.getSourcePath();
                }
                all.addAll(DiagnosticParser.parse(entry.getErrorMessage(), fallbackPath));
            }
        }
        if (all.isEmpty()
                && !snapshot.isOverallValid()
                && snapshot.getOverallErrorMessage() != null
                && !snapshot.getOverallErrorMessage().trim().isEmpty()) {
            all.addAll(DiagnosticParser.parse(snapshot.getOverallErrorMessage(), firstManifest));
        }
        return all;
    }

    private static String normalizeQuery(String query) {
        if (query == null) {
            return "";
        }
        return query.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean containsNormalized(String value, String normalizedQuery) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        return value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }
}
