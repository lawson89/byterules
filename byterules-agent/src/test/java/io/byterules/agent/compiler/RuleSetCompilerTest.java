package io.byterules.agent.compiler;

import io.byterules.bootstrap.RuleDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
        Path activeBundle = bundlesRoot.resolve("core-bundle");
        Path disabledBundle = bundlesRoot.resolve("disabled-bundle");
        Path handlersDir = activeBundle.resolve("handlers");
        Files.createDirectories(handlersDir);
        Files.createDirectories(disabledBundle);

        String javaHandler = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class SocketGuard implements RuleHandler {",
                "    public void onEnter(InvocationContext ctx) {",
                "        ctx.audit(String.valueOf(ctx.arg(0)));",
                "    }",
                "}"
        );
        Files.write(handlersDir.resolve("SocketGuard.java"), javaHandler.getBytes(StandardCharsets.UTF_8));

        String activeToml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.test'",
                "name = 'Test Bundle'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'socket-guard'",
                "classes = ['java.net.Socket']",
                "method = 'connect'",
                "handler = 'handlers/SocketGuard.java'",
                "",
                "[[rules]]",
                "id = 'disabled-rule'",
                "enabled = false",
                "classes = ['com.example.Disabled']",
                "method = 'broken'",
                "handler = 'handlers/DoesNotExist.java'",
                "",
                "[[rules]]",
                "id = 'test-only-rule'",
                "classes = ['com.example.TestTarget']",
                "method = 'ping'",
                "mode = 'TEST'",
                "action = 'BLOCK'",
                "message = 'Blocked in test mode'",
                "expr = 'true'"
        );
        Files.write(activeBundle.resolve("bundle.toml"), activeToml.getBytes(StandardCharsets.UTF_8));

        String disabledToml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.disabled'",
                "name = 'Disabled Bundle'",
                "version = '1.0.0'",
                "enabled = false",
                "",
                "[[rules]]",
                "id = 'should-not-compile'",
                "classes = ['com.example.Never']",
                "method = 'nope'",
                "handler = 'handlers/Missing.java'"
        );
        Files.write(disabledBundle.resolve("bundle.toml"), disabledToml.getBytes(StandardCharsets.UTF_8));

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
        String toml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.broken'",
                "name = 'Broken'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'valid-rule'",
                "classes = ['com.example.A']",
                "method = 'a'",
                "expr = 'true'",
                "",
                "[[rules]]",
                "id = 'broken-rule'",
                "classes = ['com.example.B']",
                "method = 'b'",
                "handler = 'missing/Broken.java'"
        );

        Path manifest = tempDir.resolve("bundle.toml");
        Files.write(manifest, toml.getBytes(StandardCharsets.UTF_8));

        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compile(tempDir, null, false));
        assertTrue(ex.getMessage().contains("io.byterules.broken:broken-rule"));
    }
}