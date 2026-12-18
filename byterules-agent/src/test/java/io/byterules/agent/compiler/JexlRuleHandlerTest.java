package io.byterules.agent.compiler;

import io.byterules.agent.TestResources;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleBlockedException;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.JexlException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JexlRuleHandlerTest {

    private final JexlEngine engine = JexlEngineFactory.createDefaultEngine();

    @AfterEach
    void clearContext() {
        RuleContext.current().clear();
        RuleContext.global().clear();
    }

    @Test
    void evaluatesLogBlockAndInjectActionsWithBoundVariables() throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Pay"), null, null, null, "pay");

        List<String> audits = new ArrayList<>();

        // AUDIT action
        RuleDefinition logRule = new RuleDefinition(
                "test-bundle",
                "log-high",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "High payment detected",
                HandlerSource.jexlExpr("args[0] != null && args[0] > 100 && user == 'alice'"));
        JexlRuleHandler logHandler = JexlRuleHandler.compile(logRule, engine);

        try (RuleContext rc = RuleContext.open().withUser("alice")) {
            InvocationContext lowCtx = new InvocationContext("Pay#pay", null, new Object[]{50}, null, null, audits::add);
            logHandler.onEnter(lowCtx);
            assertTrue(audits.isEmpty());

            InvocationContext highCtx = new InvocationContext("Pay#pay", null, new Object[]{250}, null, null, audits::add);
            logHandler.onEnter(highCtx);
            assertEquals(1, audits.size());
            assertTrue(audits.get(0).contains("[user=alice]"));
            assertTrue(audits.get(0).endsWith("High payment detected"));
        }

        // BLOCK action
        audits.clear();
        RuleDefinition blockRule = new RuleDefinition(
                "test-bundle",
                "block-high",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                "Blocked payment",
                HandlerSource.jexlExpr("args[0] > 500"));
        JexlRuleHandler blockHandler = JexlRuleHandler.compile(blockRule, engine);

        InvocationContext blockCtx = new InvocationContext("Pay#pay", null, new Object[]{1000}, null, null, audits::add);
        RuleBlockedException secEx = assertThrows(RuleBlockedException.class, () -> blockHandler.onEnter(blockCtx));
        assertEquals("Blocked payment", secEx.getMessage());
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Blocked payment"));

        // INJECT action on EXIT
        audits.clear();
        RuleDefinition injectRule = new RuleDefinition(
                "test-bundle",
                "inject-return",
                true,
                target,
                RuleWhen.EXIT,
                RuleMode.SECURITY,
                RuleAction.INJECT,
                null,
                HandlerSource.jexlExpr("ctx.setReturnValue('REDACTED')"));
        JexlRuleHandler injectHandler = JexlRuleHandler.compile(injectRule, engine);

        InvocationContext exitCtx = new InvocationContext("Pay#pay", null, new Object[0], "secret", null, audits::add);
        injectHandler.onEnter(exitCtx);
        assertEquals("secret", exitCtx.returnValue());
        injectHandler.onExit(exitCtx);
        assertEquals("REDACTED", exitCtx.returnValue());
    }

    @Test
    void compilesAndExecutesStandaloneJexlScript(@TempDir Path tempDir) throws Throwable {
        Path scriptFile = TestResources.copyTo(
                "fixtures/compiler/jexl/check.jexl",
                tempDir.resolve("check.jexl"));

        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Calc"), null, null, null, "sum");
        RuleDefinition rule = new RuleDefinition(
                "test-bundle",
                "script-rule",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "Sum exceeded 100",
                HandlerSource.jexlScript("check.jexl", scriptFile));

        JexlRuleHandler handler = JexlRuleHandler.compile(rule, engine);
        List<String> audits = new ArrayList<>();
        InvocationContext ctx = new InvocationContext("Calc#sum", null, new Object[]{60, 50}, null, null, audits::add);
        handler.onEnter(ctx);

        assertEquals(110, ctx.ruleContext().get("lastTotal", Integer.class));
        assertEquals(110, ctx.ruleContext().get("viaCtx", Integer.class));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Sum exceeded 100"));
    }

    @ParameterizedTest(name = "blocks: {0}")
    @ValueSource(strings = {
            "java.lang.System.exit(1)",
            "java.lang.Runtime.getRuntime().exec('echo pwned')",
            "java.lang.Class.forName('java.lang.Runtime')",
            "ctx.getClass().getName()",
            "new('java.lang.String', 'x')",
            "new('java.lang.ProcessBuilder', 'echo')"
    })
    void blocksDangerousJdkCallsViaRestrictedPermissions(String expr) {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Sec"), null, null, null, "test");
        RuleDefinition captureRule = new RuleDefinition(
                "test-bundle",
                "sec-capture",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.INJECT,
                null,
                HandlerSource.jexlExpr("ruleContext.put('escapeResult', (" + expr + "))"));
        InvocationContext ctx = new InvocationContext("Sec#test", null, new Object[0]);
        try {
            JexlRuleHandler captureHandler = JexlRuleHandler.compile(captureRule, engine);
            captureHandler.onEnter(ctx);
            assertNull(
                    ctx.ruleContext().get("escapeResult"),
                    "Expected blocked expression to evaluate to null or throw: " + expr);
        } catch (RuleCompilationException | JexlException expected) {
            // Blocked by JEXL sandbox at compile or evaluation time
        } catch (Throwable t) {
            throw new AssertionError("Unexpected throwable for expression: " + expr, t);
        }
    }

    @Test
    void verifiesJexlArithmeticTruthiness() throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Truth"), null, null, null, "check");
        List<String> audits = new ArrayList<>();

        String[] falsyExprs = { "null", "false", "0", "0.0", "''", "'   '" };
        for (int i = 0; i < falsyExprs.length; i++) {
            RuleDefinition rule = new RuleDefinition(
                    "test-bundle",
                    "falsy-" + i,
                    true,
                    target,
                    RuleWhen.ENTRY,
                    RuleMode.SECURITY,
                    RuleAction.AUDIT,
                    "should-not-fire",
                    HandlerSource.jexlExpr(falsyExprs[i]));
            JexlRuleHandler.compile(rule, engine)
                    .onEnter(new InvocationContext("Truth#check", null, new Object[0], null, null, audits::add));
        }
        assertEquals(Collections.emptyList(), audits);

        String[] truthyExprs = { "true", "42", "'ok'" };
        for (int i = 0; i < truthyExprs.length; i++) {
            RuleDefinition rule = new RuleDefinition(
                    "test-bundle",
                    "truthy-" + i,
                    true,
                    target,
                    RuleWhen.ENTRY,
                    RuleMode.SECURITY,
                    RuleAction.AUDIT,
                    "fired-" + i,
                    HandlerSource.jexlExpr(truthyExprs[i]));
            JexlRuleHandler.compile(rule, engine)
                    .onEnter(new InvocationContext("Truth#check", null, new Object[0], null, null, audits::add));
        }
        assertEquals(truthyExprs.length, audits.size());
        assertTrue(audits.get(0).endsWith("fired-0"));
        assertTrue(audits.get(1).endsWith("fired-1"));
        assertTrue(audits.get(2).endsWith("ok"));
    }

    @Test
    void supportsCustomStringReturnMessageForAuditAndBlock(@TempDir Path tempDir) throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Sql"), null, null, null, "query");
        Path scriptFile = TestResources.copyTo(
                "fixtures/compiler/jexl/custom-audit.jexl",
                tempDir.resolve("custom-audit.jexl"));

        RuleDefinition auditRule = new RuleDefinition(
                "test-bundle",
                "custom-audit",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "fallback-audit-message",
                HandlerSource.jexlScript("custom-audit.jexl", scriptFile));
        JexlRuleHandler auditHandler = JexlRuleHandler.compile(auditRule, engine);

        List<String> audits = new ArrayList<>();
        auditHandler.onEnter(new InvocationContext("Sql#query", null, new Object[] { "normal" }, null, null, audits::add));
        assertTrue(audits.isEmpty());

        auditHandler.onEnter(
                new InvocationContext("Sql#query", null, new Object[] { "union select" }, null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Suspicious: union select"));

        RuleDefinition blockRule = new RuleDefinition(
                "test-bundle",
                "custom-block",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                "fallback-block-message",
                HandlerSource.jexlExpr("'Blocked input: ' + args[0]"));
        JexlRuleHandler blockHandler = JexlRuleHandler.compile(blockRule, engine);

        audits.clear();
        SecurityException thrown = assertThrows(
                SecurityException.class,
                () -> blockHandler.onEnter(
                        new InvocationContext("Sql#query", null, new Object[] { "bad" }, null, null, audits::add)));
        assertEquals("Blocked input: bad", thrown.getMessage());
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Blocked input: bad"));

        RuleDefinition blankBlockRule = new RuleDefinition(
                "test-bundle",
                "blank-block",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.BLOCK,
                "fallback-block-message",
                HandlerSource.jexlExpr("'   '"));
        JexlRuleHandler blankBlockHandler = JexlRuleHandler.compile(blankBlockRule, engine);

        audits.clear();
        blankBlockHandler.onEnter(
                new InvocationContext("Sql#query", null, new Object[] { "ok" }, null, null, audits::add));
        assertTrue(audits.isEmpty());
    }
    @Test
    void reportsCompilationErrorOnInvalidSyntaxOrMissingScript(@TempDir Path tempDir) {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, null, null, "run");

        RuleDefinition badExpr = new RuleDefinition(
                "test-bundle",
                "bad-expr",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                null,
                HandlerSource.jexlExpr("args[0] ==="));
        assertThrows(RuleCompilationException.class, () -> JexlRuleHandler.compile(badExpr, engine));

        RuleDefinition missingScript = new RuleDefinition(
                "test-bundle",
                "missing-script",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                null,
                HandlerSource.jexlScript("missing.jexl", tempDir.resolve("missing.jexl")));
        assertThrows(RuleCompilationException.class, () -> JexlRuleHandler.compile(missingScript, engine));
    }

    @Test
    void exposesArgShortcutsAndSharedHelpersInJexl() throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Gateway"), null, null, null, "call");
        List<String> audits = new ArrayList<>();

        RuleDefinition helperRule = new RuleDefinition(
                "test-bundle",
                "helper-checks",
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "Helper matched",
                HandlerSource.jexlExpr(
                        "argCount >= 3"
                                + " && text.startsWithAnyIgnoreCase(arg0, 'ldap://', 'rmi://')"
                                + " && sql.hasInjectionPattern(arg1)"
                                + " && proc.isShell(arg2)"
                                + " && net.isCloudMetadataIp(net.host(arg3))"
                                + " && pii.maskEmail(ctx.argString(0)).length() > 0"));

        JexlRuleHandler handler = JexlRuleHandler.compile(helperRule, engine);

        // Null and empty args must not throw
        handler.onEnter(new InvocationContext("Gateway#call", null, null, null, null, audits::add));
        assertTrue(audits.isEmpty());

        handler.onEnter(new InvocationContext(
                "Gateway#call",
                null,
                new Object[]{"LDAP://evil", "SELECT * FROM u WHERE 1=1 OR 1=1", "/bin/bash", "http://169.254.169.254/latest"},
                null,
                null,
                audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Helper matched"));
    }
}
