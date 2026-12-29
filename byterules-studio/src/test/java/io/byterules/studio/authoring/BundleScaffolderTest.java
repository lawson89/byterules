package io.byterules.studio.authoring;

import io.byterules.agent.cli.BundleValidator;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundleScaffolderTest {

    @TempDir
    Path tempDir;

    @Test
    void createBundleAndAddAllRuleTypesValidateCleanly() {
        BundleScaffolder scaffolder = new BundleScaffolder();

        ScaffoldResult bundleResult = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "io.example.security",
                "Example Security Bundle",
                "1.0.0",
                "Test bundle",
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                true));

        assertTrue(Files.isRegularFile(bundleResult.getManifestFile()));
        assertTrue(Files.isDirectory(bundleResult.getBundleDirectory().resolve("handlers")));
        assertTrue(Files.isDirectory(bundleResult.getBundleDirectory().resolve("scripts")));

        ScaffoldResult javaRule = scaffolder.addRule(new NewRuleRequest(
                bundleResult.getBundleDirectory(),
                "block-shell-exec",
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                "Shell blocked",
                NewRuleRequest.TargetKind.CLASSES,
                Collections.singletonList("java.lang.ProcessBuilder"),
                Collections.singletonList("start"),
                Collections.<String>emptyList(),
                HandlerSourceType.JAVA_FILE,
                null,
                null,
                null));
        assertNotNull(javaRule.getCreatedHandlerOrScriptFile());
        assertTrue(Files.isRegularFile(javaRule.getCreatedHandlerOrScriptFile()));

        ScaffoldResult jexlScriptRule = scaffolder.addRule(new NewRuleRequest(
                bundleResult.getBundleDirectory(),
                "audit-sql",
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "SQL audited",
                NewRuleRequest.TargetKind.SUPERTYPE,
                Collections.singletonList("java.sql.Statement"),
                Collections.singletonList("execute"),
                Collections.<String>emptyList(),
                HandlerSourceType.JEXL_SCRIPT,
                null,
                null,
                null));
        assertNotNull(jexlScriptRule.getCreatedHandlerOrScriptFile());
        assertTrue(Files.isRegularFile(jexlScriptRule.getCreatedHandlerOrScriptFile()));

        scaffolder.addRule(new NewRuleRequest(
                bundleResult.getBundleDirectory(),
                "block-jndi",
                RuleWhen.ENTRY,
                RuleMode.TEST,
                RuleAction.BLOCK,
                "JNDI blocked",
                NewRuleRequest.TargetKind.CLASS_REGEX,
                Collections.singletonList("javax\\.naming\\..*"),
                Collections.singletonList("lookup"),
                Collections.singletonList("java.lang.String"),
                HandlerSourceType.JEXL_EXPR,
                null,
                null,
                "arg0 != null && arg0.startsWith('ldap://')"));

        BundleValidator validator = new BundleValidator();
        BundleValidator.ValidationResult validation = validator.validate(
                Collections.singletonList(bundleResult.getBundleDirectory()), true);
        assertEquals(1, validation.getEnabledBundleCount());
        assertEquals(4, validation.getTotalCompiledRules());
    }

    @Test
    void rejectsInvalidIdsPathTraversalDuplicateRulesAndExistingBundleDir() {
        BundleScaffolder scaffolder = new BundleScaffolder();

        assertThrows(IllegalArgumentException.class, () -> scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "../escape",
                "Bad",
                "1.0.0",
                "",
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                false)));

        ScaffoldResult created = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "valid-bundle",
                "Valid",
                "1.0.0",
                "",
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                true));

        assertThrows(IllegalArgumentException.class, () -> scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "valid-bundle",
                "Duplicate",
                "1.0.0",
                "",
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                false)));

        assertThrows(IllegalArgumentException.class, () -> scaffolder.addRule(new NewRuleRequest(
                created.getBundleDirectory(),
                "starter-audit-rule",
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "Dup",
                NewRuleRequest.TargetKind.CLASSES,
                Collections.singletonList("com.example.Foo"),
                Collections.singletonList("bar"),
                Collections.<String>emptyList(),
                HandlerSourceType.JEXL_EXPR,
                null,
                null,
                "true")));

        assertThrows(IllegalArgumentException.class, () -> scaffolder.addRule(new NewRuleRequest(
                created.getBundleDirectory(),
                "bad-script",
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "Bad script",
                NewRuleRequest.TargetKind.CLASSES,
                Collections.singletonList("com.example.Foo"),
                Collections.singletonList("bar"),
                Collections.<String>emptyList(),
                HandlerSourceType.JEXL_SCRIPT,
                null,
                "../evil.jexl",
                null)));
    }

    @Test
    void jexlTemplateDocumentsExactBindingsAndQuotesControlCharacters() throws Exception {
        BundleScaffolder scaffolder = new BundleScaffolder();
        ScaffoldResult bundleResult = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "io.example.jexldoc",
                "JEXL Doc Bundle",
                "1.0.0",
                "Test",
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                false));

        ScaffoldResult scriptRule = scaffolder.addRule(new NewRuleRequest(
                bundleResult.getBundleDirectory(),
                "inspect-sql",
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "Audit SQL",
                NewRuleRequest.TargetKind.CLASSES,
                Collections.singletonList("java.sql.Statement"),
                Collections.singletonList("execute"),
                Collections.<String>emptyList(),
                HandlerSourceType.JEXL_SCRIPT,
                null,
                null,
                null));

        String scriptText = new String(
                Files.readAllBytes(scriptRule.getCreatedHandlerOrScriptFile()), StandardCharsets.UTF_8);
        assertTrue(scriptText.contains("arg0..arg3"));
        assertTrue(scriptText.contains("sql"));
        assertTrue(scriptText.contains("self"));
        assertTrue(scriptText.contains("signature"));
        assertTrue(scriptText.contains("rule"));
        assertTrue(scriptText.contains("globalContext"));
        assertFalse(scriptText.contains("arg9"));
        assertFalse(scriptText.contains("jdbc"));

        String expected = "\"a\\b\\f\\n\\r\\t\\u0000\\u001F\\u007F\\\\\\\"\"";
        assertEquals(expected, BundleScaffolder.quoteTomlString("a\b\f\n\r\t\u0000\u001F\u007F\\\""));
        assertEquals("\"\"", BundleScaffolder.quoteTomlString(null));
    }

    @Test
    void addRuleRollsBackCreatedFileWhenManifestWriteFails() throws Exception {
        BundleScaffolder scaffolder = new BundleScaffolder();
        ScaffoldResult bundleResult = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "io.example.rollback",
                "Rollback Bundle",
                "1.0.0",
                "Test",
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                false));

        Path manifest = bundleResult.getManifestFile();
        Path scriptsDir = bundleResult.getBundleDirectory().resolve("scripts");
        Files.createDirectories(scriptsDir);
        Path expectedScript = scriptsDir.resolve("rollback-rule.jexl");

        // Replace manifest content with valid TOML, then make it read-only to force append failure.
        boolean readOnlySet = manifest.toFile().setReadOnly();
        if (!readOnlySet) {
            return;
        }
        try {
            assertThrows(IllegalStateException.class, () -> scaffolder.addRule(new NewRuleRequest(
                    bundleResult.getBundleDirectory(),
                    "rollback-rule",
                    RuleWhen.ENTRY,
                    RuleMode.SECURITY,
                    RuleAction.AUDIT,
                    "Rollback test",
                    NewRuleRequest.TargetKind.CLASSES,
                    Collections.singletonList("com.example.Target"),
                    Collections.singletonList("run"),
                    Collections.<String>emptyList(),
                    HandlerSourceType.JEXL_SCRIPT,
                    null,
                    "rollback-rule.jexl",
                    null)));
            assertFalse(Files.exists(expectedScript));
        } finally {
            manifest.toFile().setWritable(true);
        }
    }
}
