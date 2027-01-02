package io.byterules.studio.dryrun;

import io.byterules.agent.config.RuleWhen;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleBlockedException;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.studio.dryrun.TypedValueSpec.ValueType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleDryRunServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void executesJexlExprJexlScriptJavaRedactTimeoutAndErrorCases() throws Exception {
        Path bundleDir = tempDir.resolve("dryrun-bundle");
        Files.createDirectories(bundleDir.resolve("handlers"));
        Files.createDirectories(bundleDir.resolve("scripts"));

        String manifest = ""
                + "[bundle]\n"
                + "id = 'test.dryrun'\n"
                + "name = 'DryRun Bundle'\n"
                + "version = '1.0.0'\n"
                + "enabled = true\n"
                + "default_mode = 'SECURITY'\n"
                + "default_action = 'BLOCK'\n\n"
                + "[[rules]]\n"
                + "id = 'block-large-transfer'\n"
                + "class = 'com.example.PaymentService'\n"
                + "method = 'transfer'\n"
                + "when = 'ENTRY'\n"
                + "action = 'BLOCK'\n"
                + "message = 'Blocked transfer'\n"
                + "expr = 'ctx.argDouble(0, 0.0) > 1000 && ruleContext.get(\"role\") != \"ADMIN\"'\n\n"
                + "[[rules]]\n"
                + "id = 'audit-script'\n"
                + "class = 'com.example.SqlService'\n"
                + "method = 'query'\n"
                + "when = 'ENTRY'\n"
                + "action = 'AUDIT'\n"
                + "message = 'SQL audit'\n"
                + "script = 'scripts/audit.jexl'\n\n"
                + "[[rules]]\n"
                + "id = 'redact-map'\n"
                + "class = 'com.example.CustomerService'\n"
                + "method = 'getProfile'\n"
                + "when = 'EXIT'\n"
                + "action = 'INJECT'\n"
                + "message = 'Redacted'\n"
                + "handler = 'handlers/RedactHandler.java'\n\n"
                + "[[rules]]\n"
                + "id = 'throw-error'\n"
                + "class = 'com.example.BrokenService'\n"
                + "method = 'boom'\n"
                + "when = 'ENTRY'\n"
                + "action = 'AUDIT'\n"
                + "handler = 'handlers/BoomHandler.java'\n\n"
                + "[[rules]]\n"
                + "id = 'slow-rule'\n"
                + "class = 'com.example.SlowService'\n"
                + "method = 'sleep'\n"
                + "when = 'ENTRY'\n"
                + "action = 'AUDIT'\n"
                + "handler = 'handlers/SlowHandler.java'\n";

        Files.write(bundleDir.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));

        String auditScript = ""
                + "ctx.audit('Custom audit for user=' + user + ', sql=' + arg0);\n"
                + "ruleContext.put('audited', true);\n"
                + "false;\n";
        Files.write(bundleDir.resolve("scripts/audit.jexl"), auditScript.getBytes(StandardCharsets.UTF_8));

        String redactJava = ""
                + "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                + "import io.byterules.bootstrap.InvocationContext;\n"
                + "import io.byterules.bootstrap.helpers.PiiHelpers;\n"
                + "import java.util.Map;\n"
                + "public final class RedactHandler extends AbstractRuleHandler {\n"
                + "    @Override\n"
                + "    public void onExit(InvocationContext ctx) {\n"
                + "        Map profile = (Map) returnValueAs(ctx, Map.class);\n"
                + "        if (profile != null) {\n"
                + "            ctx.setReturnValue(PiiHelpers.redactMap(profile, new String[] { \"ssn\" }));\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        Files.write(bundleDir.resolve("handlers/RedactHandler.java"), redactJava.getBytes(StandardCharsets.UTF_8));

        String boomJava = ""
                + "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                + "import io.byterules.bootstrap.InvocationContext;\n"
                + "public final class BoomHandler extends AbstractRuleHandler {\n"
                + "    @Override\n"
                + "    public void onEnter(InvocationContext ctx) {\n"
                + "        throw new IllegalStateException(\"boom\");\n"
                + "    }\n"
                + "}\n";
        Files.write(bundleDir.resolve("handlers/BoomHandler.java"), boomJava.getBytes(StandardCharsets.UTF_8));

        String slowJava = ""
                + "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                + "import io.byterules.bootstrap.InvocationContext;\n"
                + "public final class SlowHandler extends AbstractRuleHandler {\n"
                + "    @Override\n"
                + "    public void onEnter(InvocationContext ctx) throws Throwable {\n"
                + "        Thread.sleep(2000L);\n"
                + "    }\n"
                + "}\n";
        Files.write(bundleDir.resolve("handlers/SlowHandler.java"), slowJava.getBytes(StandardCharsets.UTF_8));

        RuleDryRunService service = new RuleDryRunService();

        // 1. JEXL_EXPR -> BLOCKED
        DryRunResult blocked = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:block-large-transfer",
                false,
                RuleWhen.ENTRY,
                "com.example.PaymentService.transfer(double, java.lang.String)",
                Arrays.asList(TypedValueSpec.of(ValueType.DOUBLE, "2500.0"), TypedValueSpec.string("alice")),
                null,
                "bob",
                Collections.singletonMap("role", TypedValueSpec.string("USER")),
                5000L));
        assertEquals(DryRunOutcome.BLOCKED, blocked.getOutcome());
        assertEquals("test.dryrun:block-large-transfer", blocked.getBlockedRuleId());
        assertFalse(blocked.getAuditEvents().isEmpty());

        // 2. JEXL_EXPR with ADMIN role -> ALLOWED
        DryRunResult allowed = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:block-large-transfer",
                false,
                RuleWhen.ENTRY,
                "com.example.PaymentService.transfer(double, java.lang.String)",
                Arrays.asList(TypedValueSpec.of(ValueType.DOUBLE, "2500.0"), TypedValueSpec.string("alice")),
                null,
                "admin-user",
                Collections.singletonMap("role", TypedValueSpec.string("ADMIN")),
                5000L));
        assertEquals(DryRunOutcome.ALLOWED, allowed.getOutcome());

        // 3. JEXL_SCRIPT -> ALLOWED + custom audit + context snapshot
        DryRunResult scriptRes = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:audit-script",
                false,
                RuleWhen.ENTRY,
                "com.example.SqlService.query(java.lang.String)",
                Collections.singletonList(TypedValueSpec.string("SELECT * FROM users")),
                null,
                "analyst",
                new LinkedHashMap<String, TypedValueSpec>(),
                5000L));
        assertEquals(DryRunOutcome.ALLOWED, scriptRes.getOutcome());
        assertEquals(1, scriptRes.getAuditEvents().size());
        assertTrue(scriptRes.getAuditEvents().get(0).getMessage().contains("user=analyst"));
        assertEquals(Boolean.TRUE, scriptRes.getContextSnapshot().get("audited"));

        // 4. JAVA_FILE EXIT + INJECT with JSON Map -> RETURN_OVERRIDDEN
        DryRunResult redacted = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:redact-map",
                false,
                RuleWhen.EXIT,
                "com.example.CustomerService.getProfile(java.lang.String)",
                Collections.singletonList(TypedValueSpec.string("cust-1")),
                TypedValueSpec.of(ValueType.JSON, "{\"name\":\"Alice\",\"ssn\":\"123-45-6789\"}"),
                "agent",
                Collections.<String, TypedValueSpec>emptyMap(),
                5000L));
        assertEquals(DryRunOutcome.RETURN_OVERRIDDEN, redacted.getOutcome());
        assertTrue(redacted.isReturnValueOverridden());
        Map<?, ?> resultMap = (Map<?, ?>) redacted.getFinalReturnValue();
        assertEquals("Alice", resultMap.get("name"));
        assertFalse("123-45-6789".equals(resultMap.get("ssn")));

        // 5. Handler runtime error -> HANDLER_ERROR
        DryRunResult handlerErr = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:throw-error",
                false,
                RuleWhen.ENTRY,
                "com.example.BrokenService.boom()",
                Collections.<TypedValueSpec>emptyList(),
                null,
                "u",
                Collections.<String, TypedValueSpec>emptyMap(),
                5000L));
        assertEquals(DryRunOutcome.HANDLER_ERROR, handlerErr.getOutcome());
        assertEquals(IllegalStateException.class.getName(), handlerErr.getErrorClassName());

        // 6. Timeout -> TIMED_OUT
        DryRunResult timedOut = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:slow-rule",
                false,
                RuleWhen.ENTRY,
                "com.example.SlowService.sleep()",
                Collections.<TypedValueSpec>emptyList(),
                null,
                "u",
                Collections.<String, TypedValueSpec>emptyMap(),
                150L));
        assertEquals(DryRunOutcome.TIMED_OUT, timedOut.getOutcome());

        // 7. Missing rule -> COMPILE_ERROR
        DryRunResult missingRule = service.execute(new DryRunRequest(
                bundleDir,
                "test.dryrun:non-existent",
                false,
                RuleWhen.ENTRY,
                "",
                Collections.<TypedValueSpec>emptyList(),
                null,
                null,
                Collections.<String, TypedValueSpec>emptyMap(),
                5000L));
        assertEquals(DryRunOutcome.COMPILE_ERROR, missingRule.getOutcome());
    }

    @Test
    void isolatesAndRestoresGlobalContextBetweenDryRuns() throws Exception {
        Path bundleDir = tempDir.resolve("global-isolation-bundle");
        Files.createDirectories(bundleDir.resolve("scripts"));

        String manifest = ""
                + "[bundle]\n"
                + "id = 'test.isolation'\n"
                + "name = 'Isolation Bundle'\n"
                + "version = '1.0.0'\n"
                + "enabled = true\n\n"
                + "[[rules]]\n"
                + "id = 'write-global'\n"
                + "class = 'com.example.A'\n"
                + "method = 'm'\n"
                + "when = 'ENTRY'\n"
                + "action = 'AUDIT'\n"
                + "script = 'scripts/write-global.jexl'\n\n"
                + "[[rules]]\n"
                + "id = 'read-global'\n"
                + "class = 'com.example.B'\n"
                + "method = 'm'\n"
                + "when = 'ENTRY'\n"
                + "action = 'AUDIT'\n"
                + "script = 'scripts/read-global.jexl'\n";
        Files.write(bundleDir.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));
        Files.write(bundleDir.resolve("scripts/write-global.jexl"),
                "globalContext.put('leaked', 'yes'); false;".getBytes(StandardCharsets.UTF_8));
        Files.write(bundleDir.resolve("scripts/read-global.jexl"),
                "ruleContext.put('sawLeaked', globalContext.containsKey('leaked')); ruleContext.put('sawPre', globalContext.containsKey('preExisting')); false;".getBytes(StandardCharsets.UTF_8));

        RuleDryRunService service = new RuleDryRunService();
        RuleContext.global().clear();
        RuleContext.global().put("preExisting", "keep-me");
        try {
            DryRunResult first = service.execute(new DryRunRequest(
                    bundleDir,
                    "test.isolation:write-global",
                    false,
                    RuleWhen.ENTRY,
                    "com.example.A.m()",
                    Collections.<TypedValueSpec>emptyList(),
                    null,
                    "u1",
                    Collections.<String, TypedValueSpec>emptyMap(),
                    2000L));
            assertEquals(DryRunOutcome.ALLOWED, first.getOutcome());
            assertEquals("keep-me", RuleContext.global().get("preExisting"));
            assertFalse(RuleContext.global().containsKey("leaked"));

            DryRunResult second = service.execute(new DryRunRequest(
                    bundleDir,
                    "test.isolation:read-global",
                    false,
                    RuleWhen.ENTRY,
                    "com.example.B.m()",
                    Collections.<TypedValueSpec>emptyList(),
                    null,
                    "u2",
                    Collections.<String, TypedValueSpec>emptyMap(),
                    2000L));
            assertEquals(DryRunOutcome.ALLOWED, second.getOutcome());
            assertEquals(Boolean.FALSE, second.getContextSnapshot().get("sawLeaked"));
            assertEquals(Boolean.FALSE, second.getContextSnapshot().get("sawPre"));
            assertEquals("keep-me", RuleContext.global().get("preExisting"));
        } finally {
            RuleContext.global().clear();
        }
    }

    @Test
    void detachesAuditSinkImmediatelyOnTimeout() throws Exception {
        Path bundleDir = tempDir.resolve("timeout-sink-bundle");
        Files.createDirectories(bundleDir.resolve("handlers"));

        String manifest = ""
                + "[bundle]\n"
                + "id = 'test.timeout'\n"
                + "name = 'Timeout Bundle'\n"
                + "version = '1.0.0'\n"
                + "enabled = true\n\n"
                + "[[rules]]\n"
                + "id = 'spin-rule'\n"
                + "class = 'com.example.Spin'\n"
                + "method = 'loop'\n"
                + "when = 'ENTRY'\n"
                + "action = 'AUDIT'\n"
                + "handler = 'handlers/SpinHandler.java'\n";
        Files.write(bundleDir.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));

        String spinJava = ""
                + "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                + "import io.byterules.bootstrap.InvocationContext;\n"
                + "public final class SpinHandler extends AbstractRuleHandler {\n"
                + "    @Override\n"
                + "    public void onEnter(InvocationContext ctx) {\n"
                + "        long deadline = System.currentTimeMillis() + 600L;\n"
                + "        while (System.currentTimeMillis() < deadline) {\n"
                + "            Thread.yield();\n"
                + "        }\n"
                + "    }\n"
                + "}\n";
        Files.write(bundleDir.resolve("handlers/SpinHandler.java"), spinJava.getBytes(StandardCharsets.UTF_8));

        int baselineListeners = RuleDispatcher.getAuditListeners().size();
        RuleDryRunService service = new RuleDryRunService();
        DryRunResult result = service.execute(new DryRunRequest(
                bundleDir,
                "test.timeout:spin-rule",
                false,
                RuleWhen.ENTRY,
                "com.example.Spin.loop()",
                Collections.<TypedValueSpec>emptyList(),
                null,
                "u",
                Collections.<String, TypedValueSpec>emptyMap(),
                100L));
        assertEquals(DryRunOutcome.TIMED_OUT, result.getOutcome());
        assertEquals(baselineListeners, RuleDispatcher.getAuditListeners().size());

        AuditEvent afterTimeout = new AuditEvent(
                Instant.now(), "b", "r", "AUDIT", "sig", "u", "after");
        for (AuditSink listener : RuleDispatcher.getAuditListeners()) {
            listener.audit(afterTimeout);
        }
        new InvocationContext("sig", null, new Object[0]).audit(afterTimeout);
        assertTrue(result.getAuditEvents().isEmpty());
    }

    @Test
    void dryRunResultStaticFactoriesPopulateInvariantsAndDefensiveCopies() {
        List<AuditEvent> mutableEvents = new ArrayList<>();
        AuditEvent ev = new AuditEvent(Instant.now(), "b", "r", "AUDIT", "sig", "u", "msg");
        mutableEvents.add(ev);
        Map<String, Object> mutableCtx = new LinkedHashMap<>();
        mutableCtx.put("k", "v");

        DryRunResult allowed = DryRunResult.allowed(12L, "in", "in", false, mutableEvents, mutableCtx);
        mutableEvents.clear();
        mutableCtx.clear();
        assertEquals(DryRunOutcome.ALLOWED, allowed.getOutcome());
        assertFalse(allowed.isReturnValueOverridden());
        assertNull(allowed.getErrorClassName());
        assertEquals(1, allowed.getAuditEvents().size());
        assertEquals("v", allowed.getContextSnapshot().get("k"));
        assertThrows(UnsupportedOperationException.class, () -> allowed.getAuditEvents().clear());
        assertThrows(UnsupportedOperationException.class, () -> allowed.getContextSnapshot().clear());

        DryRunResult overridden = DryRunResult.allowed(5L, "in", "out", true, null, null);
        assertEquals(DryRunOutcome.RETURN_OVERRIDDEN, overridden.getOutcome());
        assertTrue(overridden.isReturnValueOverridden());
        assertEquals("out", overridden.getFinalReturnValue());

        DryRunResult blocked = DryRunResult.blocked(7L, "b:r", "denied", "in", "in", false, null, null);
        assertEquals(DryRunOutcome.BLOCKED, blocked.getOutcome());
        assertEquals("b:r", blocked.getBlockedRuleId());
        assertEquals("denied", blocked.getBlockedMessage());
        assertEquals(RuleBlockedException.class.getName(), blocked.getErrorClassName());
        assertEquals("denied", blocked.getErrorMessage());
        assertNull(blocked.getStackTrace());

        DryRunResult timedOut = DryRunResult.timedOut(250L, 200L, "in", null);
        assertEquals(DryRunOutcome.TIMED_OUT, timedOut.getOutcome());
        assertEquals(TimeoutException.class.getName(), timedOut.getErrorClassName());
        assertTrue(timedOut.getErrorMessage().contains("200 ms"));
        assertEquals("in", timedOut.getFinalReturnValue());

        IllegalStateException failure = new IllegalStateException("kaboom");
        DryRunResult errored = DryRunResult.error(
                DryRunOutcome.HANDLER_ERROR, 9L, "in", "partial", true, failure, null, null);
        assertEquals(DryRunOutcome.HANDLER_ERROR, errored.getOutcome());
        assertEquals(IllegalStateException.class.getName(), errored.getErrorClassName());
        assertEquals("kaboom", errored.getErrorMessage());
        assertNotNull(errored.getStackTrace());
        assertTrue(errored.getStackTrace().contains("kaboom"));
        assertTrue(errored.isReturnValueOverridden());
        assertEquals("partial", errored.getFinalReturnValue());
    }
}
