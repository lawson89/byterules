package io.byterules.studio.authoring;

import io.byterules.agent.cli.BundleValidator;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
