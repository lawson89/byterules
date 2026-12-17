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
    void compilesMixedJaninoAndJexlRulesAndIntegratesWithRuleDispatcher(@TempDir Path tempDir) throws Throwable {
        Path handlersDir = tempDir.resolve("handlers");
        Files.createDirectories(handlersDir);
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

        String toml = String.join("\n",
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

        Path rulesFile = tempDir.resolve("rules.toml");
        Files.write(rulesFile, toml.getBytes(StandardCharsets.UTF_8));

        CompiledRuleSet prodSet = compiler.compile(rulesFile, null, false);
        assertEquals(1, prodSet.size());
        assertTrue(prodSet.findById("socket-guard").isPresent());
        assertFalse(prodSet.findById("disabled-rule").isPresent());
        assertFalse(prodSet.findById("test-only-rule").isPresent());

        List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(audits::add);
        RuleDispatcher.setRegistry(prodSet.getRegistry());

        RuleDispatcher.onEnter("java.net.Socket#connect", null, new Object[]{"10.0.0.1"});
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("] 10.0.0.1"));

        CompiledRuleSet testSet = compiler.compile(rulesFile, null, true);
        assertEquals(2, testSet.size());
        assertTrue(testSet.findById("test-only-rule").isPresent());

        RuleDispatcher.setRegistry(testSet.getRegistry());
        assertThrows(
                SecurityException.class,
                () -> RuleDispatcher.onEnter("com.example.TestTarget#ping", null, new Object[0]));
    }

    @Test
    void failsAtomicallyIfAnyActiveRuleFailsToCompile(@TempDir Path tempDir) throws Exception {
        String toml = String.join("\n",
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

        Path rulesFile = tempDir.resolve("rules.toml");
        Files.write(rulesFile, toml.getBytes(StandardCharsets.UTF_8));

        RuleCompilationException ex = assertThrows(
                RuleCompilationException.class,
                () -> compiler.compile(rulesFile, null, false));
        assertTrue(ex.getMessage().contains("broken-rule"));
    }
}
