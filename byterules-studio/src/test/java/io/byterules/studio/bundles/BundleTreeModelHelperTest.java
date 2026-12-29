package io.byterules.studio.bundles;

import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.studio.authoring.ValidationDiagnostic;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleTreeModelHelperTest {

    private static BundleEntry sampleEntry(List<RuleDefinition> rules, List<RuleDefinition> skipped) {
        BundleMetadata meta = new BundleMetadata(
                "com.acme.sec",
                "Acme Security",
                "1.2.3",
                "Security guards",
                "security",
                Collections.<String>emptyList(),
                "Acme",
                null,
                "Apache-2.0",
                null,
                null,
                null,
                null,
                true,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                Collections.<String>emptyList());
        Path dir = Paths.get("/tmp/acme-sec");
        Path manifest = dir.resolve("bundle.toml");
        RuleBundle bundle = new RuleBundle(dir, manifest, meta, rules, skipped);
        return new BundleEntry(dir, manifest, bundle, true, rules.size(), null, "");
    }

    private static RuleDefinition sampleRule(String id, RuleMode mode, RuleAction action, String message) {
        return new RuleDefinition(
                "com.acme.sec",
                id,
                true,
                new TargetMatcherSpec(
                        Collections.singletonList("java.lang.ProcessBuilder"),
                        null,
                        null,
                        null,
                        Collections.singletonList("start"),
                        Collections.<String>emptyList()),
                RuleWhen.ENTRY,
                mode,
                action,
                message,
                HandlerSource.jexlExpr("true"));
    }

    @Test
    void filtersByNameIdRuleIdActionAndBlankQuery() {
        RuleDefinition rule = sampleRule("block-shell", RuleMode.SECURITY, RuleAction.BLOCK, "No shell");
        BundleEntry entry = sampleEntry(Collections.singletonList(rule), Collections.<RuleDefinition>emptyList());

        assertTrue(BundleTreeModelHelper.matchesBundleFilter(entry, ""));
        assertTrue(BundleTreeModelHelper.matchesBundleFilter(entry, null));
        assertTrue(BundleTreeModelHelper.matchesBundleFilter(entry, "acme security"));
        assertTrue(BundleTreeModelHelper.matchesBundleFilter(entry, "com.acme.sec"));
        assertTrue(BundleTreeModelHelper.matchesBundleFilter(entry, "block-shell"));
        assertTrue(BundleTreeModelHelper.matchesBundleFilter(entry, "BLOCK"));
        assertFalse(BundleTreeModelHelper.matchesBundleFilter(entry, "nonexistent-xyz"));

        assertTrue(BundleTreeModelHelper.matchesBundleHeader(entry, "Acme Security"));
        assertTrue(BundleTreeModelHelper.matchesBundleHeader(entry, "com.acme.sec"));
        assertTrue(BundleTreeModelHelper.matchesBundleHeader(entry, "Security guards"));
        assertTrue(BundleTreeModelHelper.matchesBundleHeader(entry, "security"));
        assertTrue(BundleTreeModelHelper.matchesBundleHeader(entry, "1.2.3"));
        assertTrue(BundleTreeModelHelper.matchesBundleHeader(entry, "acme-sec"));
        assertFalse(BundleTreeModelHelper.matchesBundleHeader(entry, "block-shell"));

        assertTrue(BundleTreeModelHelper.matchesRuleFilter(rule, "block"));
        assertTrue(BundleTreeModelHelper.matchesRuleFilter(rule, "entry"));
        assertFalse(BundleTreeModelHelper.matchesRuleFilter(rule, "AUDIT"));
    }

    @Test
    void formatsRuleCountAndSkippedTestRules() {
        RuleDefinition active = sampleRule("r1", RuleMode.SECURITY, RuleAction.BLOCK, "Block");
        RuleDefinition skipped = sampleRule("t1", RuleMode.TEST, RuleAction.INJECT, "Inject fault");

        BundleEntry zeroActiveOneSkipped = sampleEntry(
                Collections.<RuleDefinition>emptyList(),
                Collections.singletonList(skipped));
        assertEquals("0 active, 1 test skipped",
                BundleTreeModelHelper.formatRuleCountSummary(zeroActiveOneSkipped.getBundle()));

        BundleEntry oneActive = sampleEntry(
                Collections.singletonList(active),
                Collections.<RuleDefinition>emptyList());
        assertEquals("1 rule", BundleTreeModelHelper.formatRuleCountSummary(oneActive.getBundle()));

        BundleEntry oneActiveOneSkipped = sampleEntry(
                Collections.singletonList(active),
                Collections.singletonList(skipped));
        assertEquals("1 active, 1 test skipped",
                BundleTreeModelHelper.formatRuleCountSummary(oneActiveOneSkipped.getBundle()));
    }

    @Test
    void formatsWorkspaceStatusAndCollectsDiagnostics() {
        RuleDefinition skipped = sampleRule("t1", RuleMode.TEST, RuleAction.INJECT, "Inject fault");
        BundleEntry validEntry = sampleEntry(
                Collections.<RuleDefinition>emptyList(),
                Collections.singletonList(skipped));
        BundleWorkspaceSnapshot validSnapshot = new BundleWorkspaceSnapshot(
                Collections.singletonList(validEntry.getSourcePath()),
                false,
                Collections.singletonList(validEntry),
                true,
                1,
                0,
                null);
        assertEquals("Valid: 1 enabled bundle, 0 compiled rules (1 test skipped)",
                BundleTreeModelHelper.formatWorkspaceStatusSummary(validSnapshot));

        BundleEntry errorEntry = BundleEntry.error(Paths.get("/tmp/broken"), "Invalid TOML at line 4, column 2");
        BundleWorkspaceSnapshot failedSnapshot = new BundleWorkspaceSnapshot(
                Collections.singletonList(Paths.get("/tmp/broken")),
                false,
                Collections.singletonList(errorEntry),
                false,
                0,
                0,
                "Validation failed");
        List<ValidationDiagnostic> diags = BundleTreeModelHelper.collectDiagnostics(failedSnapshot);
        assertFalse(diags.isEmpty());
        assertTrue(BundleTreeModelHelper.formatWorkspaceStatusSummary(failedSnapshot).startsWith("Validation failed:"));
    }
}
