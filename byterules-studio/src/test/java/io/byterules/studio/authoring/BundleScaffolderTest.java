package io.byterules.studio.authoring;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
                NewRuleRequest.TargetKind.SUPERTYPE,
                Collections.singletonList("javax.naming.Context"),
                Collections.singletonList("lookup"),
                Collections.singletonList("java.lang.String"),
                HandlerSourceType.JEXL_EXPR,
                null,
                null,
                "arg0 != null && arg0.startsWith('ldap://')"));

        CompiledRuleSet compiled = new RuleSetCompiler().compile(
                bundleResult.getBundleDirectory(), null, true);
        assertEquals(1, compiled.getBundleCount());
        assertEquals(4, compiled.size());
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
    void jexlTemplateDocumentsExactBindingsAndQuotesControlCharacters() throws Throwable {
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

        assertTrue(Files.isRegularFile(scriptRule.getCreatedHandlerOrScriptFile()));
        CompiledRuleSet compiled = new RuleSetCompiler()
                .compile(bundleResult.getBundleDirectory(), Thread.currentThread().getContextClassLoader(), true);
        CompiledRule compiledRule = compiled.findById("io.example.jexldoc:inspect-sql")
                .orElseThrow(() -> new AssertionError("Missing compiled rule io.example.jexldoc:inspect-sql"));

        final List<AuditEvent> events = new ArrayList<>();
        AuditSink sink = new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
                events.add(event);
            }
        };
        RuleDispatcher.addAuditSink(sink);
        try {
            InvocationContext ctx = new InvocationContext(
                    "java.sql.Statement#execute(java.lang.String)",
                    null,
                    new Object[]{"SELECT 1"});
            RuleDispatcher.invokeEnter(compiledRule.getHandler(), ctx);
        } finally {
            RuleDispatcher.removeAuditSink(sink);
        }
        assertEquals(1, events.size());
        assertEquals("Inspected arg0 for inspect-sql", events.get(0).getMessage());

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

    @Test
    void scaffoldsBundlesWithOptionalStarterAndCustomIconsAndRejectsInvalidIcons() throws Exception {
        BundleScaffolder scaffolder = new BundleScaffolder();
        BundleLoader loader = new BundleLoader();

        // 1. No icon
        ScaffoldResult noIcon = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "io.example.noicon",
                "No Icon Bundle",
                "1.0.0",
                "",
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                false,
                null,
                null));
        RuleBundle loadedNoIcon = loader.loadBundle(noIcon.getBundleDirectory(), true);
        assertFalse(loadedNoIcon.getMetadata().findIconPath().isPresent());

        // 2. Curated starter icon
        ScaffoldResult withStarter = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "io.example.startericon",
                "Starter Icon Bundle",
                "1.0.0",
                "",
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                false,
                StarterBundleIcon.SHIELD,
                null));
        Path copiedStarter = withStarter.getBundleDirectory().resolve("icon.svg");
        assertTrue(Files.isRegularFile(copiedStarter));
        String starterToml = new String(Files.readAllBytes(withStarter.getManifestFile()), StandardCharsets.UTF_8);
        assertTrue(starterToml.contains("icon = \"icon.svg\""));
        RuleBundle loadedStarter = loader.loadBundle(withStarter.getBundleDirectory(), true);
        assertTrue(loadedStarter.getMetadata().findIconPath().isPresent());
        assertEquals(copiedStarter.toRealPath(), loadedStarter.getMetadata().findIconPath().get().toRealPath());

        // 3. Custom PNG icon
        Path sourcePng = tempDir.resolve("custom-source.png");
        byte[] pngBytes = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        Files.write(sourcePng, pngBytes);
        ScaffoldResult withCustomPng = scaffolder.createBundle(new NewBundleRequest(
                tempDir,
                "io.example.custompng",
                "Custom PNG Bundle",
                "1.0.0",
                "",
                RuleMode.TEST,
                RuleAction.AUDIT,
                false,
                null,
                sourcePng));
        Path copiedPng = withCustomPng.getBundleDirectory().resolve("icon.png");
        assertTrue(Files.isRegularFile(copiedPng));
        String pngToml = new String(Files.readAllBytes(withCustomPng.getManifestFile()), StandardCharsets.UTF_8);
        assertTrue(pngToml.contains("icon = \"icon.png\""));
        RuleBundle loadedPng = loader.loadBundle(withCustomPng.getBundleDirectory(), true);
        assertTrue(loadedPng.getMetadata().findIconPath().isPresent());
        assertEquals(copiedPng.toRealPath(), loadedPng.getMetadata().findIconPath().get().toRealPath());

        // 4. Reject invalid extension, missing file, oversized file, and both starter+custom
        Path invalidExt = tempDir.resolve("bad.txt");
        Files.write(invalidExt, "not an icon".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> scaffolder.createBundle(new NewBundleRequest(
                tempDir, "io.example.badext", "Bad Ext", "1.0.0", "", RuleMode.SECURITY, RuleAction.AUDIT,
                false, null, invalidExt)));
        assertFalse(Files.exists(tempDir.resolve("io.example.badext")));

        assertThrows(IllegalArgumentException.class, () -> scaffolder.createBundle(new NewBundleRequest(
                tempDir, "io.example.missingicon", "Missing", "1.0.0", "", RuleMode.SECURITY, RuleAction.AUDIT,
                false, null, tempDir.resolve("missing.svg"))));
        assertFalse(Files.exists(tempDir.resolve("io.example.missingicon")));

        Path oversizedPng = tempDir.resolve("huge.png");
        Files.write(oversizedPng, new byte[(int) StarterBundleIcon.MAX_ICON_FILE_BYTES + 1]);
        assertThrows(IllegalArgumentException.class, () -> scaffolder.createBundle(new NewBundleRequest(
                tempDir, "io.example.hugeicon", "Huge", "1.0.0", "", RuleMode.SECURITY, RuleAction.AUDIT,
                false, null, oversizedPng)));
        assertFalse(Files.exists(tempDir.resolve("io.example.hugeicon")));

        assertThrows(IllegalArgumentException.class, () -> scaffolder.createBundle(new NewBundleRequest(
                tempDir, "io.example.bothicons", "Both", "1.0.0", "", RuleMode.SECURITY, RuleAction.AUDIT,
                false, StarterBundleIcon.LOCK, sourcePng)));
        assertFalse(Files.exists(tempDir.resolve("io.example.bothicons")));
    }
}
