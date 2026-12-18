package io.byterules.agent.runtime;

import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.testtargets.TestTargets;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DynamicRuleManagerTest {

    private static Instrumentation instrumentation;
    private DynamicRuleManager manager;

    @BeforeAll
    static void installAgent() {
        instrumentation = ByteBuddyAgent.install();
    }

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.shutdown();
            manager = null;
        }
        RuleDispatcher.setAuditSink(null);
        ByteRulesStatus.reset();
    }

    @Test
    void instrumentsExactSupertypeRegexVoidNonVoidStaticAndContextAcrossMultipleBundles(@TempDir Path tempDir)
            throws Exception {
        Path bundleOne = tempDir.resolve("bundle-one");
        Path bundleTwo = tempDir.resolve("bundle-two");
        Path handlersDir = bundleOne.resolve("handlers");
        Files.createDirectories(handlersDir);
        Files.createDirectories(bundleTwo);

        String overrideHandler = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class OverrideReturnHandler implements RuleHandler {",
                "    public void onExit(InvocationContext ctx) {",
                "        ctx.setReturnValue(Integer.valueOf(((Integer) ctx.returnValue()).intValue() + 100));",
                "    }",
                "}"
        );
        Files.write(handlersDir.resolve("OverrideReturnHandler.java"), overrideHandler.getBytes(StandardCharsets.UTF_8));

        String tomlOne = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.sample.one'",
                "name = 'Sample Bundle One'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'audit-void-exact'",
                "classes = ['" + TestTargets.AuditSampleTarget.class.getName() + "']",
                "method = 'doWork'",
                "expr = 'ctx.audit(ctx.currentUser() + \":\" + ctx.arg(0))'",
                "",
                "[[rules]]",
                "id = 'override-int-exit'",
                "classes = ['" + TestTargets.AuditSampleTarget.class.getName() + "']",
                "method = 'compute'",
                "when = 'EXIT'",
                "handler = 'handlers/OverrideReturnHandler.java'",
                "",
                "[[rules]]",
                "id = 'block-static-regex'",
                "class_regex = '.*\\$AuditSampleTarget$'",
                "method = 'greet'",
                "action = 'BLOCK'",
                "message = 'Static greet blocked'",
                "expr = 'ctx.arg(0) == \"forbidden\"'"
        );
        Files.write(bundleOne.resolve("bundle.toml"), tomlOne.getBytes(StandardCharsets.UTF_8));

        String tomlTwo = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.sample.two'",
                "name = 'Sample Bundle Two'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'supertype-audit'",
                "supertype = '" + TestTargets.PaymentGateway.class.getName() + "'",
                "method = 'charge'",
                "expr = 'ctx.audit(\"pay:\" + ctx.arg(0) + \":\" + ctx.arg(1))'",
                "",
                "[[rules]]",
                "id = 'supertype-block'",
                "supertype = '" + TestTargets.PaymentGateway.class.getName() + "'",
                "method = 'charge'",
                "action = 'BLOCK'",
                "message = 'High amount blocked'",
                "expr = 'ctx.arg(1) > 1000'"
        );
        Files.write(bundleTwo.resolve("bundle.toml"), tomlTwo.getBytes(StandardCharsets.UTF_8));

        List<String> audits = new ArrayList<String>();
        RuleDispatcher.setAuditSink(audits::add);

        manager = new DynamicRuleManager(instrumentation, Arrays.asList(bundleOne, bundleTwo));
        ReloadResult result = manager.reload();
        assertTrue(result.isSuccess());
        assertEquals(2, result.getActiveBundleCount());
        assertEquals(5, result.getActiveRuleCount());

        assertTrue(ByteRulesStatus.isActive());
        AgentStatus multiStatus = ByteRulesStatus.current();
        assertTrue(multiStatus.isActive());
        assertEquals(2, multiStatus.getActiveBundleCount());
        assertEquals(5, multiStatus.getActiveRuleCount());
        assertTrue(multiStatus.isLastReloadSuccess());
        assertNull(multiStatus.getLastReloadError());
        assertTrue(multiStatus.getLastReloadEpochMillis() > 0L);
        assertEquals(2, multiStatus.getBundles().size());
        BundleStatus statusOne = multiStatus.getBundles().get(0);
        assertEquals("io.byterules.sample.one", statusOne.getId());
        assertEquals("Sample Bundle One", statusOne.getName());
        assertEquals("1.0.0", statusOne.getVersion());
        assertTrue(statusOne.isEnabled());
        assertEquals(3, statusOne.getRuleCount());
        BundleStatus statusTwo = multiStatus.getBundles().get(1);
        assertEquals("io.byterules.sample.two", statusTwo.getId());
        assertEquals("Sample Bundle Two", statusTwo.getName());
        assertEquals("1.0.0", statusTwo.getVersion());
        assertTrue(statusTwo.isEnabled());
        assertEquals(2, statusTwo.getRuleCount());

        TestTargets.AuditSampleTarget sample = new TestTargets.AuditSampleTarget();
        try (RuleContext rc = RuleContext.open().withUser("alice")) {
            sample.doWork("login");
        }
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).contains("[user=alice]"));
        assertTrue(audits.get(0).endsWith("] alice:login"));

        assertEquals(106, sample.compute(5));
        assertEquals("hello,bob", TestTargets.AuditSampleTarget.greet("bob"));
        assertThrows(SecurityException.class, () -> TestTargets.AuditSampleTarget.greet("forbidden"));

        TestTargets.PaymentGateway gateway = new TestTargets.StripeGateway();
        assertEquals("charged:acct1:50", gateway.charge("acct1", 50));
        assertEquals(3, audits.size());
        assertTrue(audits.get(2).endsWith("] pay:acct1:50"));
        assertThrows(SecurityException.class, () -> gateway.charge("acct1", 5000));
    }

    @Test
    void hooksRealJavaBaseClassesAndRestoresOnShutdown(@TempDir Path tempDir) throws Exception {
        String toml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.jdk.hooks'",
                "name = 'JDK Hooks'",
                "version = '1.0.0'",
                "default_action = 'BLOCK'",
                "",
                "[[rules]]",
                "id = 'base64-decode-audit'",
                "classes = ['java.util.Base64$Decoder']",
                "method = 'decode'",
                "message = 'Base64 decode blocked by ByteRules'",
                "expr = 'ctx.argCount() == 1 && ctx.arg(0) == \"blocked\"'",
                "",
                "[[rules]]",
                "id = 'process-builder-block'",
                "classes = ['java.lang.ProcessBuilder']",
                "method = 'start'",
                "message = 'ProcessBuilder.start blocked'",
                "expr = 'true'"
        );

        Path manifest = tempDir.resolve("bundle.toml");
        Files.write(manifest, toml.getBytes(StandardCharsets.UTF_8));

        manager = new DynamicRuleManager(instrumentation, tempDir);
        ReloadResult result = manager.reload();
        assertTrue(result.isSuccess());
        assertEquals(1, result.getActiveBundleCount());

        Base64.Decoder decoder = Base64.getDecoder();
        byte[] ok = decoder.decode("aGVsbG8=");
        assertEquals("hello", new String(ok, StandardCharsets.UTF_8));
        assertThrows(SecurityException.class, () -> decoder.decode("blocked"));

        ProcessBuilder pb = new ProcessBuilder("echo", "hi");
        assertThrows(SecurityException.class, pb::start);

        assertTrue(ByteRulesStatus.isActive());
        manager.shutdown();
        manager = null;

        assertFalse(ByteRulesStatus.isActive());
        assertEquals(AgentStatus.inactive(), ByteRulesStatus.current());
        assertEquals(5, decoder.decode("blocked").length);
    }

    @Test
    void hotReloadSupportsZeroRetransformLogicUpdatesRollbackAndTargetDeltas(@TempDir Path tempDir) throws Exception {
        Path handlersDir = tempDir.resolve("handlers");
        Files.createDirectories(handlersDir);

        String handlerV1 = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class AlphaHandler implements RuleHandler {",
                "    public void onExit(InvocationContext ctx) {",
                "        ctx.setReturnValue(\"v1\");",
                "    }",
                "}"
        );
        Path handlerFile = handlersDir.resolve("AlphaHandler.java");
        Files.write(handlerFile, handlerV1.getBytes(StandardCharsets.UTF_8));

        String tomlV1 = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.hotreload'",
                "name = 'Hot Reload'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'alpha-rule'",
                "classes = ['" + TestTargets.HotReloadTargetAlpha.class.getName() + "']",
                "method = 'ping'",
                "when = 'EXIT'",
                "handler = 'handlers/AlphaHandler.java'"
        );
        Path manifest = tempDir.resolve("bundle.toml");
        Files.write(manifest, tomlV1.getBytes(StandardCharsets.UTF_8));

        TestTargets.HotReloadTargetAlpha alpha = new TestTargets.HotReloadTargetAlpha();
        TestTargets.HotReloadTargetBeta beta = new TestTargets.HotReloadTargetBeta();
        assertEquals("alpha-orig", alpha.ping());
        assertEquals("beta-orig", beta.pong());

        manager = new DynamicRuleManager(instrumentation, tempDir);
        ReloadResult r1 = manager.reload();
        assertTrue(r1.isSuccess());
        assertEquals(1, r1.getActiveBundleCount());
        assertTrue(r1.isTargetsChanged());
        assertTrue(r1.getRetransformedClasses().contains(TestTargets.HotReloadTargetAlpha.class.getName()));
        assertFalse(r1.getRetransformedClasses().contains(TestTargets.HotReloadTargetBeta.class.getName()));
        assertEquals("v1", alpha.ping());

        AgentStatus initialStatus = ByteRulesStatus.current();
        assertTrue(initialStatus.isActive());
        assertTrue(initialStatus.isLastReloadSuccess());
        assertNull(initialStatus.getLastReloadError());
        assertTrue(initialStatus.getLastReloadEpochMillis() > 0L);
        assertEquals(manager.getRetransformationCount(), initialStatus.getRetransformationCount());

        long retransformsBeforeLogicEdit = manager.getRetransformationCount();

        // 1. Logic-only edit -> 0 retransformations
        String handlerV2 = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class AlphaHandler implements RuleHandler {",
                "    public void onExit(InvocationContext ctx) {",
                "        ctx.setReturnValue(\"v2\");",
                "    }",
                "}"
        );
        Files.write(handlerFile, handlerV2.getBytes(StandardCharsets.UTF_8));

        ReloadResult r2 = manager.reload();
        assertTrue(r2.isSuccess());
        assertEquals(1, r2.getActiveBundleCount());
        assertFalse(r2.isTargetsChanged());
        assertTrue(r2.getRetransformedClasses().isEmpty());
        assertEquals(retransformsBeforeLogicEdit, manager.getRetransformationCount());
        assertEquals("v2", alpha.ping());

        AgentStatus logicReloadStatus = ByteRulesStatus.current();
        assertTrue(logicReloadStatus.isActive());
        assertTrue(logicReloadStatus.isLastReloadSuccess());
        assertNull(logicReloadStatus.getLastReloadError());
        assertTrue(logicReloadStatus.getLastReloadEpochMillis() >= initialStatus.getLastReloadEpochMillis());
        assertEquals(retransformsBeforeLogicEdit, logicReloadStatus.getRetransformationCount());
        assertEquals(1, logicReloadStatus.getActiveBundleCount());
        assertEquals(1, logicReloadStatus.getActiveRuleCount());

        // 2. Broken Java edit -> reload fails atomically, previous v2 stays active
        Files.write(handlerFile, "public class AlphaHandler { BROKEN SYNTAX".getBytes(StandardCharsets.UTF_8));
        ReloadResult rBrokenJava = manager.reload();
        assertFalse(rBrokenJava.isSuccess());
        assertEquals(1, rBrokenJava.getActiveBundleCount());
        assertEquals("v2", alpha.ping());

        AgentStatus brokenJavaStatus = ByteRulesStatus.current();
        assertTrue(brokenJavaStatus.isActive());
        assertFalse(brokenJavaStatus.isLastReloadSuccess());
        assertNotNull(brokenJavaStatus.getLastReloadError());
        assertEquals(1, brokenJavaStatus.getActiveBundleCount());
        assertEquals(1, brokenJavaStatus.getActiveRuleCount());
        assertEquals("io.byterules.hotreload", brokenJavaStatus.getBundles().get(0).getId());

        // Restore valid handler, then test malformed TOML rollback
        Files.write(handlerFile, handlerV2.getBytes(StandardCharsets.UTF_8));
        Files.write(manifest, "[bundle\nbroken_toml = ".getBytes(StandardCharsets.UTF_8));
        ReloadResult rBrokenToml = manager.reload();
        assertFalse(rBrokenToml.isSuccess());
        assertEquals(1, rBrokenToml.getActiveBundleCount());
        assertEquals("v2", alpha.ping());

        AgentStatus brokenTomlStatus = ByteRulesStatus.current();
        assertTrue(brokenTomlStatus.isActive());
        assertFalse(brokenTomlStatus.isLastReloadSuccess());
        assertNotNull(brokenTomlStatus.getLastReloadError());
        assertEquals(1, brokenTomlStatus.getActiveBundleCount());
        assertEquals(1, brokenTomlStatus.getActiveRuleCount());
        assertEquals("io.byterules.hotreload", brokenTomlStatus.getBundles().get(0).getId());

        // 3. Target delta: remove Alpha, add Beta -> both delta classes retransformed
        String tomlBetaOnly = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.hotreload'",
                "name = 'Hot Reload'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'beta-rule'",
                "classes = ['" + TestTargets.HotReloadTargetBeta.class.getName() + "']",
                "method = 'pong'",
                "when = 'EXIT'",
                "expr = 'ctx.setReturnValue(\"beta-hooked\")'"
        );
        Files.write(manifest, tomlBetaOnly.getBytes(StandardCharsets.UTF_8));

        ReloadResult r3 = manager.reload();
        assertTrue(r3.isSuccess());
        assertTrue(r3.isTargetsChanged());
        assertTrue(r3.getRetransformedClasses().contains(TestTargets.HotReloadTargetAlpha.class.getName()));
        assertTrue(r3.getRetransformedClasses().contains(TestTargets.HotReloadTargetBeta.class.getName()));
        assertEquals("alpha-orig", alpha.ping());
        assertEquals("beta-hooked", beta.pong());

        AgentStatus deltaStatus = ByteRulesStatus.current();
        assertTrue(deltaStatus.isActive());
        assertTrue(deltaStatus.isLastReloadSuccess());
        assertNull(deltaStatus.getLastReloadError());
        assertTrue(deltaStatus.getRetransformationCount() > retransformsBeforeLogicEdit);
        assertEquals(manager.getRetransformationCount(), deltaStatus.getRetransformationCount());
    }
}