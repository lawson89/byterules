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

        RuleDispatcher.onEnter("java.net.Socket#connect", null, new Object[]{"10.0.0.1"});
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("] 10.0.0.1"));

        CompiledRuleSet testSet = compiler.compile(bundlesRoot, null, true);
        assertEquals(2, testSet.size());
        assertTrue(testSet.findById("io.byterules.test:test-only-rule").isPresent());

        RuleDispatcher.setRegistry(testSet.getRegistry());
        assertThrows(
                SecurityException.class,
                () -> RuleDispatcher.onEnter("com.example.TestTarget#ping", null, new Object[0]));
    }

    @Test
    void failsAtomicallyIfAnyActiveRuleFailsToCompile(@TempDir Path tempDir) throws Exception {
        TestResources.copyTo("fixtures/compiler/ruleset/broken/bundle.toml", tempDir.resolve("bundle.toml"));

        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compile(tempDir, null, false));
        assertTrue(ex.getMessage().contains("io.byterules.broken:broken-rule"));
    }
}