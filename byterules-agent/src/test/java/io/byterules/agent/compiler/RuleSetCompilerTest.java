package io.byterules.agent.compiler;

import io.byterules.agent.TestResources;
import io.byterules.bootstrap.RuleDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleSetCompilerTest {

    private final RuleSetCompiler compiler = new RuleSetCompiler();

    @AfterEach
    void resetDispatcher() {
        RuleDispatcher.setRegistry(null);
        RuleDispatcher.setAuditSink(null);
    }

    @Test
    void compilesMixedJaninoAndJexlRulesAcrossBundlesAndIntegratesWithRuleDispatcher(@TempDir Path tempDir)
            throws Throwable {
        Path bundlesRoot = tempDir.resolve("bundles");
        TestResources.copyFiles(
                "fixtures/compiler/ruleset/core-bundle",
                bundlesRoot.resolve("core-bundle"),
                "bundle.toml",
                "handlers/SocketGuard.java"
        );
        TestResources.copyFiles(
                "fixtures/compiler/ruleset/disabled-bundle",
                bundlesRoot.resolve("disabled-bundle"),
                "bundle.toml"
        );

        CompiledRuleSet prodSet = compiler.compile(bundlesRoot, null, false);
        assertEquals(1, prodSet.getBundleCount());
        assertEquals("io.byterules.test", prodSet.getBundles().get(0).getId());
        assertEquals(1, prodSet.size());
        assertTrue(prodSet.findById("io.byterules.test:socket-guard").isPresent());
        assertEquals(
                "io.byterules.test",
                prodSet.findById("io.byterules.test:socket-guard").get().getBundleMetadata().getId());
        assertFalse(prodSet.findById("io.byterules.test:disabled-rule").isPresent());
        assertFalse(prodSet.findById("io.byterules.test:test-only-rule").isPresent());
        assertFalse(prodSet.findById("io.byterules.disabled:should-not-compile").isPresent());

        List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(audits::add);
        RuleDispatcher.setRegistry(prodSet.getRegistry());

        RuleDispatcher.onEnter("java.net.Socket#connect", null, "java.net.Socket#connect", null, new Object[]{"10.0.0.1"});
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("] 10.0.0.1"));

        CompiledRuleSet testSet = compiler.compile(bundlesRoot, null, true);
        assertEquals(2, testSet.size());
        assertTrue(testSet.findById("io.byterules.test:test-only-rule").isPresent());

        RuleDispatcher.setRegistry(testSet.getRegistry());
        assertThrows(
                SecurityException.class,
                () -> RuleDispatcher.onEnter("com.example.TestTarget#ping", null, "com.example.TestTarget#ping", null, new Object[0]));
    }

    @Test
    void failsAtomicallyIfAnyActiveRuleFailsToCompile(@TempDir Path tempDir) throws Exception {
        TestResources.copyTo("fixtures/compiler/ruleset/broken/bundle.toml", tempDir.resolve("bundle.toml"));

        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compile(tempDir, null, false));
        assertTrue(ex.getMessage().contains("io.byterules.broken:broken-rule"));
    }

    @Test
    void compilesBundleWithSiblingJavaHelperAndPreservesRuleOrder(@TempDir Path tempDir) throws Throwable {
        Path handlersDir = tempDir.resolve("handlers");
        java.nio.file.Files.createDirectories(handlersDir);
        java.nio.file.Files.write(handlersDir.resolve("SharedGuardHelper.java"), String.join("\n",
                "package custom.bundle;",
                "public final class SharedGuardHelper {",
                "    public static String format(String s) { return \"fmt:\" + s; }",
                "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(handlersDir.resolve("CustomRuleHandler.java"), String.join("\n",
                "package custom.bundle;",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "public class CustomRuleHandler extends AbstractRuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        audit(ctx, SharedGuardHelper.format(argString(ctx, 0)));",
                "    }",
                "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(tempDir.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = \"custom.multi\"",
                "name = \"Custom Multi\"",
                "version = \"1.0.0\"",
                "enabled = true",
                "",
                "[[rules]]",
                "id = \"jexl-first\"",
                "when = \"ENTRY\"",
                "action = \"AUDIT\"",
                "message = \"jexl\"",
                "classes = [\"com.example.App\"]",
                "method = \"run\"",
                "expr = \"argCount > 0\"",
                "",
                "[[rules]]",
                "id = \"java-second\"",
                "when = \"ENTRY\"",
                "action = \"AUDIT\"",
                "classes = [\"com.example.App\"]",
                "method = \"run\"",
                "handler = \"handlers/CustomRuleHandler.java\"").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        CompiledRuleSet ruleSet = compiler.compile(tempDir, null, false);
        assertEquals(2, ruleSet.size());
        assertEquals("custom.multi:jexl-first", ruleSet.getCompiledRules().get(0).getDefinition().getQualifiedId());
        assertEquals("custom.multi:java-second", ruleSet.getCompiledRules().get(1).getDefinition().getQualifiedId());

        List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(audits::add);
        RuleDispatcher.setRegistry(ruleSet.getRegistry());
        RuleDispatcher.onEnter("com.example.App#run", null, "com.example.App#run", null, new Object[]{"val"});
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).endsWith("jexl"));
        assertTrue(audits.get(1).endsWith("fmt:val"));
    }

    public static final class SampleDto {
        private final String email;

        public SampleDto(String email) {
            this.email = email;
        }

        public String getEmail() {
            return email;
        }
    }

    @Test
    void jexlAllowPermitsDtoAccessPerBundleWithoutLeakingToSiblings(@TempDir Path tempDir) throws Throwable {
        Path allowedBundle = tempDir.resolve("allowed-bundle");
        Path restrictedBundle = tempDir.resolve("restricted-bundle");
        java.nio.file.Files.createDirectories(allowedBundle);
        java.nio.file.Files.createDirectories(restrictedBundle);

        java.nio.file.Files.write(allowedBundle.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'allow.bundle'",
                "name = 'Allowed Bundle'",
                "version = '1.0.0'",
                "jexl_allow = ['io.byterules.agent.compiler.*']",
                "",
                "[[rules]]",
                "id = 'inspect-dto'",
                "class = 'com.example.DtoSvc'",
                "method = 'process'",
                "action = 'AUDIT'",
                "expr = \"arg0.getEmail() == 'vip@acme.test' ? 'vip-email' : ''\"").getBytes(java.nio.charset.StandardCharsets.UTF_8));

        java.nio.file.Files.write(restrictedBundle.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'restricted.bundle'",
                "name = 'Restricted Bundle'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'blocked-dto'",
                "class = 'com.example.DtoSvc'",
                "method = 'other'",
                "action = 'AUDIT'",
                "expr = \"arg0.getEmail() == 'vip@acme.test'\"").getBytes(java.nio.charset.StandardCharsets.UTF_8));

        CompiledRuleSet ruleSet = compiler.compile(
                java.util.Arrays.asList(allowedBundle, restrictedBundle), null, false);

        List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(audits::add);
        RuleDispatcher.setRegistry(ruleSet.getRegistry());

        RuleDispatcher.onEnter("com.example.DtoSvc#process", null, "process(SampleDto)", null,
                new Object[]{new SampleDto("vip@acme.test")});
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("vip-email"));

        audits.clear();
        RuleDispatcher.onEnter("com.example.DtoSvc#other", null, "other(SampleDto)", null,
                new Object[]{new SampleDto("vip@acme.test")});
        assertEquals(1, audits.size(), "Restricted bundle should report an ERROR audit event under strict mode");
        assertTrue(audits.get(0).contains("[ERROR]"), audits.get(0));
        assertFalse(audits.get(0).contains("[AUDIT]"), audits.get(0));
    }

    @Test
    void excludesBrokenDisabledAndTestGatedJavaHandlersWhenTestModeDisabled(@TempDir Path tempDir) throws Exception {
        Path bundleDir = java.nio.file.Files.createDirectories(tempDir.resolve("inactive-java-bundle"));
        Path handlersDir = java.nio.file.Files.createDirectories(bundleDir.resolve("handlers"));

        java.nio.file.Files.write(handlersDir.resolve("Helper.java"), String.join("\n",
                "public final class Helper {",
                "    public static String tag() { return \"helper-ok\"; }",
                "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(handlersDir.resolve("ActiveHandler.java"), String.join("\n",
                "import io.byterules.bootstrap.AbstractRuleHandler;",
                "import io.byterules.bootstrap.InvocationContext;",
                "public class ActiveHandler extends AbstractRuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        audit(ctx, Helper.tag());",
                "    }",
                "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(handlersDir.resolve("DisabledBroken.java"),
                "public class DisabledBroken { this_is_invalid( ; }".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Files.write(handlersDir.resolve("TestBroken.java"),
                "public class TestBroken { also_invalid( ; }".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        java.nio.file.Files.write(bundleDir.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'io.byterules.inactive'",
                "name = 'Inactive Exclusion Test'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'active-rule'",
                "class = 'com.example.App'",
                "method = 'run'",
                "handler = 'handlers/ActiveHandler.java'",
                "",
                "[[rules]]",
                "id = 'disabled-rule'",
                "enabled = false",
                "class = 'com.example.App'",
                "method = 'run'",
                "handler = 'handlers/DisabledBroken.java'",
                "",
                "[[rules]]",
                "id = 'test-only-rule'",
                "mode = 'TEST'",
                "class = 'com.example.App'",
                "method = 'run'",
                "handler = 'handlers/TestBroken.java'").getBytes(java.nio.charset.StandardCharsets.UTF_8));

        CompiledRuleSet compiled = compiler.compile(bundleDir, null, false);
        assertEquals(1, compiled.size());

        assertThrows(RuleCompilationException.class, () -> compiler.compile(bundleDir, null, true));
    }

    @Test
    void jexlCompileTimeValidationAcceptsAllowedStaticPrefixAndRejectsTypo(@TempDir Path tempDir) throws Exception {
        Path allowedBundle = java.nio.file.Files.createDirectories(tempDir.resolve("static-allow-bundle"));
        java.nio.file.Files.write(allowedBundle.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'static.allow'",
                "name = 'Static Allow Bundle'",
                "version = '1.0.0'",
                "jexl_allow = ['com.acme.*']",
                "",
                "[[rules]]",
                "id = 'static-prefix'",
                "class = 'com.example.App'",
                "method = 'check'",
                "action = 'AUDIT'",
                "expr = \"com.acme.Helper.check(arg0)\"").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(1, compiler.compile(allowedBundle, null, false).size());

        Path typoBundle = java.nio.file.Files.createDirectories(tempDir.resolve("typo-bundle"));
        java.nio.file.Files.write(typoBundle.resolve("bundle.toml"), String.join("\n",
                "[bundle]",
                "id = 'typo.bundle'",
                "name = 'Typo Bundle'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'typo-var'",
                "class = 'com.example.App'",
                "method = 'check'",
                "action = 'BLOCK'",
                "expr = \"agr0 == 'bad'\"").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class, () -> compiler.compile(typoBundle, null, false));
        assertTrue(ex.getMessage().contains("Unknown JEXL variable 'agr0'"), ex.getMessage());
    }
}