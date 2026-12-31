package io.byterules.agent.runtime;

import io.byterules.agent.TestResources;
import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleBlockedException;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.testtargets.TestTargets;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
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
        Path bundleOne = TestResources.copyFiles(
                "fixtures/runtime/multi-bundle/bundle-one",
                tempDir.resolve("bundle-one"),
                "bundle.toml",
                "handlers/OverrideReturnHandler.java");
        Path bundleTwo = TestResources.copyFiles(
                "fixtures/runtime/multi-bundle/bundle-two",
                tempDir.resolve("bundle-two"),
                "bundle.toml");

        List<String> audits = new ArrayList<>();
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
        TestResources.copyTo("fixtures/runtime/jdk-hooks/bundle.toml", tempDir.resolve("bundle.toml"));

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
        Path handlerFile = TestResources.copyTo(
                "fixtures/runtime/hotreload/AlphaHandlerV1.java",
                tempDir.resolve("handlers").resolve("AlphaHandler.java"));
        Path manifest = TestResources.copyTo(
                "fixtures/runtime/hotreload/bundle-v1.toml",
                tempDir.resolve("bundle.toml"));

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
        TestResources.copyTo("fixtures/runtime/hotreload/AlphaHandlerV2.java", handlerFile);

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
        TestResources.copyTo("fixtures/runtime/hotreload/AlphaHandlerV2.java", handlerFile);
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
        TestResources.copyTo("fixtures/runtime/hotreload/bundle-beta-only.toml", manifest);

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

    @Test
    void phaseAwareAdviceOverloadsAndConstructorInstrumentation(@TempDir Path tempDir) throws Exception {
        TestTargets.OverloadAndPhaseTarget target = new TestTargets.OverloadAndPhaseTarget("init");
        Path bundleDir = tempDir.resolve("phase-bundle");
        Path handlersDir = bundleDir.resolve("handlers");
        Files.createDirectories(handlersDir);

        Path recorderHandler = handlersDir.resolve("PhaseRecorder.java");
        String handlerSrc = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class PhaseRecorder implements RuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        ctx.audit(\"ENTER\");",
                "    }",
                "    @Override public void onExit(InvocationContext ctx) {",
                "        ctx.audit(\"EXIT\");",
                "    }",
                "}");
        Files.write(recorderHandler, handlerSrc.getBytes(StandardCharsets.UTF_8));

        Path manifest = bundleDir.resolve("bundle.toml");
        String entryOnlyOverloadToml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.phase'",
                "name = 'Phase Test'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'process-two-arg'",
                "classes = ['" + TestTargets.OverloadAndPhaseTarget.class.getName() + "']",
                "method = 'process'",
                "params = ['java.lang.String', 'int']",
                "when = 'ENTRY'",
                "handler = 'handlers/PhaseRecorder.java'",
                "",
                "[[rules]]",
                "id = 'ctor-both'",
                "classes = ['" + TestTargets.OverloadAndPhaseTarget.class.getName() + "']",
                "method = '<init>'",
                "params = ['java.lang.String']",
                "when = 'BOTH'",
                "handler = 'handlers/PhaseRecorder.java'");
        Files.write(manifest, entryOnlyOverloadToml.getBytes(StandardCharsets.UTF_8));

        List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(audits::add);

        this.manager = new DynamicRuleManager(instrumentation, bundleDir);
        ReloadResult r1 = manager.reload();
        assertTrue(r1.isSuccess(), () -> "Reload failed: " + r1.getErrorMessage());

        // 1-arg overload is not matched by params = ['java.lang.String', 'int']
        assertEquals("one:a", target.process("a"));
        assertTrue(audits.isEmpty());

        // 2-arg overload fires ENTRY only
        assertEquals("two:b:3", target.process("b", 3));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("ENTER"));

        // 0-arg constructor is not matched; 1-arg constructor fires BOTH (ENTER + EXIT)
        audits.clear();
        new TestTargets.OverloadAndPhaseTarget();
        assertTrue(audits.isEmpty());

        TestTargets.OverloadAndPhaseTarget constructed = new TestTargets.OverloadAndPhaseTarget("hello");
        assertEquals("hello", constructed.getLabel());
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).endsWith("ENTER"));
        assertTrue(audits.get(1).endsWith("EXIT"));

        // Changing when from ENTRY -> EXIT must trigger delta retransformation
        String exitOnlyToml = entryOnlyOverloadToml.replace("when = 'ENTRY'", "when = 'EXIT'");
        Files.write(manifest, exitOnlyToml.getBytes(StandardCharsets.UTF_8));
        ReloadResult r2 = manager.reload();
        assertTrue(r2.isSuccess());
        assertTrue(r2.isTargetsChanged());
        assertTrue(r2.getRetransformedClasses().contains(TestTargets.OverloadAndPhaseTarget.class.getName()));

        audits.clear();
        target.process("c", 4);
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("EXIT"));

        // Verify when = 'BOTH' executes both onEnter and onExit on non-void (including return override & thrown) and void methods
        String bothHandlerSrc = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class BothRecorder implements RuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        ctx.audit(\"ENTER:\" + ctx.signature());",
                "    }",
                "    @Override public void onExit(InvocationContext ctx) {",
                "        if (ctx.thrown() != null) {",
                "            ctx.audit(\"EXIT_THROWN:\" + ctx.thrown().getClass().getSimpleName());",
                "            return;",
                "        }",
                "        if (\"override\".equals(ctx.argOrNull(0))) {",
                "            ctx.setReturnValue(\"overridden\");",
                "        }",
                "        ctx.audit(\"EXIT:\" + ctx.returnValue());",
                "    }",
                "}");
        Files.write(handlersDir.resolve("BothRecorder.java"), bothHandlerSrc.getBytes(StandardCharsets.UTF_8));
        String bothBlockHandlerSrc = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "public class BothBlockRecorder implements RuleHandler {",
                "    @Override public void onEnter(InvocationContext ctx) {",
                "        if (\"block\".equals(ctx.argOrNull(0))) {",
                "            ctx.audit(\"BLOCK_ENTER\");",
                "            ctx.enforce(\"blocked on enter\");",
                "        }",
                "    }",
                "    @Override public void onExit(InvocationContext ctx) {",
                "        if (\"block\".equals(ctx.argOrNull(0))) {",
                "            ctx.audit(\"BLOCK_EXIT\");",
                "        }",
                "    }",
                "}");
        Files.write(handlersDir.resolve("BothBlockRecorder.java"), bothBlockHandlerSrc.getBytes(StandardCharsets.UTF_8));
        String bothToml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.phase'",
                "name = 'Phase Test'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'both-non-void'",
                "classes = ['" + TestTargets.OverloadAndPhaseTarget.class.getName() + "']",
                "methods = ['process', 'getLabel', 'fail']",
                "params = ['java.lang.String']",
                "when = 'BOTH'",
                "handler = 'handlers/BothRecorder.java'",
                "",
                "[[rules]]",
                "id = 'both-void'",
                "classes = ['" + TestTargets.AuditSampleTarget.class.getName() + "']",
                "method = 'doWork'",
                "when = 'BOTH'",
                "handler = 'handlers/BothRecorder.java'",
                "",
                "[[rules]]",
                "id = 'both-block'",
                "classes = ['" + TestTargets.OverloadAndPhaseTarget.class.getName() + "']",
                "method = 'process'",
                "params = ['java.lang.String']",
                "when = 'BOTH'",
                "action = 'BLOCK'",
                "handler = 'handlers/BothBlockRecorder.java'");
        Files.write(manifest, bothToml.getBytes(StandardCharsets.UTF_8));
        ReloadResult r3 = manager.reload();
        assertTrue(r3.isSuccess(), () -> "Reload failed: " + r3.getErrorMessage());

        audits.clear();
        assertEquals("overridden", target.process("override"));
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).contains("ENTER:"));
        assertTrue(audits.get(1).contains("EXIT:overridden"));

        audits.clear();
        new TestTargets.AuditSampleTarget().doWork("updated");
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).contains("ENTER:"));
        assertTrue(audits.get(1).contains("EXIT:null"));

        // Thrown exception under when = 'BOTH' must record ENTER and EXIT_THROWN and propagate original exception
        audits.clear();
        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> target.fail("boom"));
        assertEquals("boom", thrown.getMessage());
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).contains("ENTER:"));
        assertTrue(audits.get(1).contains("EXIT_THROWN:IllegalStateException"));

        // BLOCK rule throwing RuleBlockedException in onEnter under when = 'BOTH' must NOT spuriously invoke onExit
        audits.clear();
        RuleBlockedException blocked = assertThrows(
                RuleBlockedException.class,
                () -> target.process("block"));
        assertEquals("blocked on enter", blocked.getMessage());
        assertEquals(1, audits.stream().filter(a -> a.contains("BLOCK_ENTER")).count(),
                () -> "Unexpected audits: " + audits);
        assertEquals(0, audits.stream().filter(a -> a.contains("BLOCK_EXIT")).count(),
                () -> "onExit must not run when onEnter throws RuleBlockedException, got: " + audits);
        assertEquals(0, audits.stream().filter(a -> a.contains("EXIT_THROWN:")).count(),
                () -> "BothRecorder.onExit must not run when onEnter throws RuleBlockedException, got: " + audits);
    }

    @Test
    void instrumentsClassShorthandAndMultiMethodArray(@TempDir Path tempDir) throws Exception {
        TestTargets.OverloadAndPhaseTarget target = new TestTargets.OverloadAndPhaseTarget("multi");
        Path bundleDir = tempDir.resolve("multi-method-bundle");
        Files.createDirectories(bundleDir);
        Path manifest = bundleDir.resolve("bundle.toml");
        Files.write(manifest, String.join("\n",
                "[bundle]",
                "id = 'io.byterules.multimethod'",
                "name = 'Multi Method Test'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'audit-both-methods'",
                "class = '" + TestTargets.OverloadAndPhaseTarget.class.getName() + "'",
                "methods = ['process', 'getLabel']",
                "when = 'ENTRY'",
                "action = 'AUDIT'",
                "message = 'multi-hit'",
                "expr = 'true'").getBytes(StandardCharsets.UTF_8));

        List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(audits::add);

        this.manager = new DynamicRuleManager(instrumentation, bundleDir);
        ReloadResult r1 = manager.reload();
        assertTrue(r1.isSuccess(), () -> "Reload failed: " + r1.getErrorMessage());

        assertEquals("one:x", target.process("x"));
        assertEquals("multi", target.getLabel());
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).endsWith("multi-hit"));
        assertTrue(audits.get(1).endsWith("multi-hit"));
    }

    @Test
    void reloadAndUpdateAfterShutdownFailWithoutReactivating(@TempDir Path tempDir) throws Exception {
        TestResources.copyTo(
                "fixtures/runtime/hotreload/AlphaHandlerV1.java",
                tempDir.resolve("handlers").resolve("AlphaHandler.java"));
        TestResources.copyTo(
                "fixtures/runtime/hotreload/bundle-v1.toml",
                tempDir.resolve("bundle.toml"));

        DynamicRuleManager localManager = new DynamicRuleManager(instrumentation, tempDir);
        assertTrue(localManager.reload().isSuccess());
        assertTrue(ByteRulesStatus.isActive());

        localManager.shutdown();
        assertTrue(localManager.isShutDown());
        assertFalse(ByteRulesStatus.isActive());
        assertTrue(RuleDispatcher.getRegistry().isEmpty());

        ReloadResult afterShutdownReload = localManager.reload();
        assertFalse(afterShutdownReload.isSuccess());
        assertTrue(afterShutdownReload.getErrorMessage().contains("shut down"));
        assertFalse(ByteRulesStatus.isActive());
        assertTrue(RuleDispatcher.getRegistry().isEmpty());

        ReloadResult afterShutdownUpdate = localManager.updateBundlePaths(Collections.singletonList(tempDir));
        assertFalse(afterShutdownUpdate.isSuccess());
        assertTrue(afterShutdownUpdate.getErrorMessage().contains("shut down"));
        assertFalse(ByteRulesStatus.isActive());
        assertTrue(RuleDispatcher.getRegistry().isEmpty());
    }

    @Test
    void failedUpdateBundlePathsRestoresPreviousBundlePaths(@TempDir Path tempDir) throws Exception {
        Path validDir = tempDir.resolve("valid-bundle");
        TestResources.copyTo(
                "fixtures/runtime/hotreload/AlphaHandlerV1.java",
                validDir.resolve("handlers").resolve("AlphaHandler.java"));
        TestResources.copyTo(
                "fixtures/runtime/hotreload/bundle-v1.toml",
                validDir.resolve("bundle.toml"));

        Path brokenDir = tempDir.resolve("broken-bundle");
        Files.createDirectories(brokenDir);
        Files.write(brokenDir.resolve("bundle.toml"), "[bundle\nbroken = ".getBytes(StandardCharsets.UTF_8));

        manager = new DynamicRuleManager(instrumentation, validDir);
        assertTrue(manager.reload().isSuccess());
        List<Path> originalPaths = manager.getBundlePaths();

        ReloadResult failedUpdate = manager.updateBundlePaths(Collections.singletonList(brokenDir));
        assertFalse(failedUpdate.isSuccess());
        assertEquals(originalPaths, manager.getBundlePaths());
        assertTrue(manager.reload().isSuccess());
    }

    @Test
    void rollsBackOnLinkageErrorAndRethrowsVirtualMachineError(@TempDir Path tempDir) throws Exception {
        Path bundleA = tempDir.resolve("bundle-a");
        TestResources.copyTo(
                "fixtures/runtime/hotreload/AlphaHandlerV1.java",
                bundleA.resolve("handlers").resolve("AlphaHandler.java"));
        TestResources.copyTo(
                "fixtures/runtime/hotreload/bundle-v1.toml",
                bundleA.resolve("bundle.toml"));

        Path bundleB = tempDir.resolve("bundle-b");
        Files.createDirectories(bundleB);
        TestResources.copyTo(
                "fixtures/runtime/hotreload/bundle-beta-only.toml",
                bundleB.resolve("bundle.toml"));

        AtomicReference<Throwable> injectedError = new AtomicReference<>();
        Instrumentation failingInst = (Instrumentation) Proxy.newProxyInstance(
                Instrumentation.class.getClassLoader(),
                new Class<?>[]{Instrumentation.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("retransformClasses".equals(method.getName())) {
                            Throwable toThrow = injectedError.getAndSet(null);
                            if (toThrow != null) {
                                throw toThrow;
                            }
                        }
                        try {
                            return method.invoke(instrumentation, args);
                        } catch (InvocationTargetException ex) {
                            throw ex.getTargetException();
                        }
                    }
                });

        manager = new DynamicRuleManager(failingInst, bundleA);
        assertTrue(manager.reload().isSuccess());
        io.byterules.bootstrap.RuleRegistry registryBefore = RuleDispatcher.getRegistry();
        List<Path> pathsBefore = manager.getBundlePaths();

        injectedError.set(new LinkageError("simulated verify failure"));
        ReloadResult failedLinkage = manager.updateBundlePaths(Collections.singletonList(bundleB));
        assertFalse(failedLinkage.isSuccess());
        assertEquals(pathsBefore, manager.getBundlePaths());
        assertEquals(registryBefore, RuleDispatcher.getRegistry());

        injectedError.set(new InternalError("simulated vm error"));
        assertThrows(InternalError.class, () -> manager.updateBundlePaths(Collections.singletonList(bundleB)));
        assertEquals(pathsBefore, manager.getBundlePaths());
        assertEquals(registryBefore, RuleDispatcher.getRegistry());
    }

    @Test
    void ignoreMatcherAndTypeFilterAlignAndPreserveDemoAndTestTargets() {
        net.bytebuddy.matcher.ElementMatcher.Junction<net.bytebuddy.description.type.TypeDescription> matcher =
                ByteBuddyInstrumentationEngine.createIgnoreMatcher();
        String[] ignored = {
                "io.byterules.agent.ByteRulesAgent",
                "io.byterules.shaded.net.bytebuddy.ByteBuddy",
                "io.byterules.bootstrap.RuleDispatcher",
                "io.byterules.studio.ByteRulesStudioApp",
                "net.bytebuddy.agent.ByteBuddyAgent",
                "java.lang.invoke.LambdaForm",
                "jdk.internal.reflect.NativeMethodAccessorImpl",
                "sun.reflect.NativeMethodAccessorImpl",
                "sun.misc.Unsafe",
                "com.sun.proxy.$Proxy12",
                "jdk.proxy2.$Proxy99",
                "com.example.Service$$ByteBuddy$$abc",
                "com.example.Service$ByteBuddy$def",
                "com.example.Service$$Lambda$1/123",
                "com.example.OrderService$$SpringCGLIB$$0",
                "com.example.OrderService$$EnhancerBySpringCGLIB$$1234abcd",
                "com.example.OrderService$$EnhancerByCGLIB$$1234abcd",
                "com.example.Order$HibernateProxy$abc"
        };
        for (String name : ignored) {
            assertTrue(ByteBuddyInstrumentationEngine.isIgnoredTypeName(name), "Expected ignored: " + name);
            assertTrue(matcher.matches(new net.bytebuddy.description.type.TypeDescription.Latent(
                    name, 0, net.bytebuddy.description.type.TypeDescription.Generic.OBJECT)),
                    "Expected matcher to ignore: " + name);
        }

        String[] allowed = {
                "io.byterules.demo.service.CommandService",
                "io.byterules.testtargets.TestTargets",
                "com.example.PaymentService",
                "com.zaxxer.hikari.pool.HikariProxyPreparedStatement",
                "com.example.OrderService"
        };
        for (String name : allowed) {
            assertFalse(ByteBuddyInstrumentationEngine.isIgnoredTypeName(name), "Expected allowed: " + name);
            assertFalse(matcher.matches(new net.bytebuddy.description.type.TypeDescription.Latent(
                    name, 0, net.bytebuddy.description.type.TypeDescription.Generic.OBJECT)),
                    "Expected matcher to allow: " + name);
        }
    }
}