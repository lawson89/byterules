package io.byterules.agent.compiler;

import io.byterules.agent.TestResources;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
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
                Collections.singletonList("com.example.Pay"), null, "pay");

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
            RuleDispatcher.invokeEnter(logHandler, lowCtx);
            assertTrue(audits.isEmpty());

            InvocationContext highCtx = new InvocationContext("Pay#pay", null, new Object[]{250}, null, null, audits::add);
            RuleDispatcher.invokeEnter(logHandler, highCtx);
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
        RuleBlockedException secEx = assertThrows(
                RuleBlockedException.class,
                () -> RuleDispatcher.invokeEnter(blockHandler, blockCtx));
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
        RuleDispatcher.invokeEnter(injectHandler, exitCtx);
        assertEquals("secret", exitCtx.returnValue());
        RuleDispatcher.invokeExit(injectHandler, exitCtx);
        assertEquals("REDACTED", exitCtx.returnValue());
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Rule violation: test-bundle:inject-return"), audits.get(0));
    }

    @Test
    void compilesAndExecutesStandaloneJexlScript(@TempDir Path tempDir) throws Throwable {
        Path scriptFile = TestResources.copyTo(
                "fixtures/compiler/jexl/check.jexl",
                tempDir.resolve("check.jexl"));

        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Calc"), null, "sum");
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
        RuleDispatcher.invokeEnter(handler, ctx);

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
                Collections.singletonList("com.example.Sec"), null, "test");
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
                Collections.singletonList("com.example.Truth"), null, "check");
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
            RuleDispatcher.invokeEnter(
                    JexlRuleHandler.compile(rule, engine),
                    new InvocationContext("Truth#check", null, new Object[0], null, null, audits::add));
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
            RuleDispatcher.invokeEnter(
                    JexlRuleHandler.compile(rule, engine),
                    new InvocationContext("Truth#check", null, new Object[0], null, null, audits::add));
        }
        assertEquals(truthyExprs.length, audits.size());
        assertTrue(audits.get(0).endsWith("fired-0"));
        assertTrue(audits.get(1).endsWith("fired-1"));
        assertTrue(audits.get(2).endsWith("ok"));
    }

    @Test
    void supportsCustomStringReturnMessageForAuditAndBlock(@TempDir Path tempDir) throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.Sql"), null, "query");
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
        RuleDispatcher.invokeEnter(
                auditHandler,
                new InvocationContext("Sql#query", null, new Object[] { "normal" }, null, null, audits::add));
        assertTrue(audits.isEmpty());

        RuleDispatcher.invokeEnter(
                auditHandler,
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
                () -> RuleDispatcher.invokeEnter(
                        blockHandler,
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
        RuleDispatcher.invokeEnter(
                blankBlockHandler,
                new InvocationContext("Sql#query", null, new Object[] { "ok" }, null, null, audits::add));
        assertTrue(audits.isEmpty());
    }
    @Test
    void reportsCompilationErrorOnInvalidSyntaxOrMissingScript(@TempDir Path tempDir) {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, "run");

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
                Collections.singletonList("com.example.Gateway"), null, "call");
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
        RuleDispatcher.invokeEnter(
                handler,
                new InvocationContext("Gateway#call", null, null, null, null, audits::add));
        assertTrue(audits.isEmpty());

        RuleDispatcher.invokeEnter(
                handler,
                new InvocationContext(
                        "Gateway#call",
                        null,
                        new Object[]{"LDAP://evil", "SELECT * FROM u WHERE 1=1 OR 1=1", "/bin/bash", "http://169.254.169.254/latest"},
                        null,
                        null,
                        audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("Helper matched"));
    }

    @Test
    void exposesGlobalContextAndAutoReturnsOnExitInject(@TempDir Path tempDir) throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, "op");

        // 1. globalContext access
        Path globalScript = tempDir.resolve("global.jexl");
        java.nio.file.Files.write(globalScript,
                "globalContext.put('flag', 'enabled'); return 'ignored-on-entry';".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition globalRule = new RuleDefinition(
                "test-bundle", "global-access", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.INJECT, null,
                HandlerSource.jexlScript("global.jexl", globalScript));
        JexlRuleHandler globalHandler = JexlRuleHandler.compile(globalRule, engine);
        InvocationContext entryCtx = new InvocationContext("App#op", null, new Object[0], "orig", null, null);
        RuleDispatcher.invokeEnter(globalHandler, entryCtx);
        assertEquals("enabled", RuleContext.global().get("flag"));
        assertEquals("orig", entryCtx.returnValue());

        // 2. EXIT + INJECT non-null auto-return
        RuleDefinition autoReturnRule = new RuleDefinition(
                "test-bundle", "auto-ret", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, null,
                HandlerSource.jexlExpr("returnValue + ':masked'"));
        JexlRuleHandler autoReturnHandler = JexlRuleHandler.compile(autoReturnRule, engine);
        InvocationContext exitCtx = new InvocationContext("App#op", null, new Object[0], "raw", null, null);
        RuleDispatcher.invokeExit(autoReturnHandler, exitCtx);
        assertEquals("raw:masked", exitCtx.returnValue());
        assertTrue(exitCtx.isReturnValueOverridden());

        // 3. EXIT + INJECT returning null preserves existing returnValue
        RuleDefinition nullReturnRule = new RuleDefinition(
                "test-bundle", "null-ret", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, null,
                HandlerSource.jexlExpr("null"));
        JexlRuleHandler nullReturnHandler = JexlRuleHandler.compile(nullReturnRule, engine);
        InvocationContext preserveCtx = new InvocationContext("App#op", null, new Object[0], "keep", null, null);
        RuleDispatcher.invokeExit(nullReturnHandler, preserveCtx);
        assertEquals("keep", preserveCtx.returnValue());

        // 4. Explicit ctx.setReturnValue(null) is preserved even if script returns non-null
        Path explicitNullScript = tempDir.resolve("explicit-null.jexl");
        java.nio.file.Files.write(explicitNullScript,
                "ctx.setReturnValue(null); return 'fallback';".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition explicitNullRule = new RuleDefinition(
                "test-bundle", "explicit-null", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, null,
                HandlerSource.jexlScript("explicit-null.jexl", explicitNullScript));
        JexlRuleHandler explicitNullHandler = JexlRuleHandler.compile(explicitNullRule, engine);
        InvocationContext explicitCtx = new InvocationContext("App#op", null, new Object[0], "orig", null, null);
        RuleDispatcher.invokeExit(explicitNullHandler, explicitCtx);
        assertNull(explicitCtx.returnValue());
        assertTrue(explicitCtx.isReturnValueOverridden());

        // 5. Chained EXIT INJECT handlers compose
        RuleDefinition secondChainedRule = new RuleDefinition(
                "test-bundle", "chained-ret", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, null,
                HandlerSource.jexlExpr("returnValue + ':v2'"));
        JexlRuleHandler secondChainedHandler = JexlRuleHandler.compile(secondChainedRule, engine);
        RuleDispatcher.invokeExit(secondChainedHandler, exitCtx);
        assertEquals("raw:masked:v2", exitCtx.returnValue());
    }

    @Test
    void emitsInjectAuditEventsOnExitOverridesAndFailsStrictOnTypos(@TempDir Path tempDir) throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, "op");
        List<String> audits = new ArrayList<>();

        // Auto-return override emits INJECT audit event
        RuleDefinition autoInject = new RuleDefinition(
                "test-bundle", "auto-inject", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, "auto-overridden",
                HandlerSource.jexlExpr("'masked'"));
        InvocationContext autoCtx = new InvocationContext("App#op", null, new Object[0], "orig", null, audits::add);
        RuleDispatcher.invokeExit(JexlRuleHandler.compile(autoInject, engine), autoCtx);
        assertEquals("masked", autoCtx.returnValue());
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).contains("[INJECT]"));
        assertTrue(audits.get(0).endsWith("auto-overridden"));

        // Explicit ctx.setReturnValue(...) emits INJECT audit event
        audits.clear();
        Path explicitScript = tempDir.resolve("explicit-override.jexl");
        java.nio.file.Files.write(explicitScript,
                "ctx.setReturnValue('explicit'); return null;".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition explicitInject = new RuleDefinition(
                "test-bundle", "explicit-inject", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, "explicit-overridden",
                HandlerSource.jexlScript("explicit-override.jexl", explicitScript));
        InvocationContext explicitCtx = new InvocationContext("App#op", null, new Object[0], "orig", null, audits::add);
        RuleDispatcher.invokeExit(JexlRuleHandler.compile(explicitInject, engine), explicitCtx);
        assertEquals("explicit", explicitCtx.returnValue());
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).contains("[INJECT]"));
        assertTrue(audits.get(0).endsWith("explicit-overridden"));

        // Returning null without overriding emits no INJECT audit event
        audits.clear();
        RuleDefinition noOpInject = new RuleDefinition(
                "test-bundle", "noop-inject", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, "should-not-emit",
                HandlerSource.jexlExpr("null"));
        InvocationContext noOpCtx = new InvocationContext("App#op", null, new Object[0], "orig", null, audits::add);
        RuleDispatcher.invokeExit(JexlRuleHandler.compile(noOpInject, engine), noOpCtx);
        assertEquals("orig", noOpCtx.returnValue());
        assertTrue(audits.isEmpty());

        // Unknown root variables fail at compile time with DiagnosticParser-compatible prefix
        RuleDefinition typoVar = new RuleDefinition(
                "test-bundle", "typo-var", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK, "blocked",
                HandlerSource.jexlExpr("agr0 == 'bad'"));
        RuleCompilationException typoVarEx = assertThrows(
                RuleCompilationException.class, () -> JexlRuleHandler.compile(typoVar, engine));
        assertTrue(
                typoVarEx.getMessage().contains(
                        "Failed to compile JEXL expression for rule 'test-bundle:typo-var': Unknown JEXL variable 'agr0'"),
                typoVarEx.getMessage());

        RuleDefinition typoMethod = new RuleDefinition(
                "test-bundle", "typo-method", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK, "blocked",
                HandlerSource.jexlExpr("sql.hasInjectionPatern(arg0)"));
        JexlRuleHandler typoMethodHandler = JexlRuleHandler.compile(typoMethod, engine);
        assertThrows(JexlException.class, () ->
                RuleDispatcher.invokeEnter(typoMethodHandler, new InvocationContext("App#op", null, new Object[]{"' OR 1=1"})));
    }

    @Test
    void supportsFluentInvocationContextPropertiesAndRejectsActionMethodsAsProperties(@TempDir Path tempDir) throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, "op");
        Object receiver = new Object();
        Throwable failure = new IllegalStateException("boom");

        // All 12 fluent/property readers work cleanly across repeated invocations (AST caching / tryInvoke)
        RuleDefinition allPropsRule = new RuleDefinition(
                "test-bundle", "all-props", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.AUDIT, "ok",
                HandlerSource.jexlExpr(
                        "ctx.signature == 'App#op'"
                                + " && ctx.targetClass != null"
                                + " && ctx.self != null"
                                + " && size(ctx.args) == 1 && ctx.args[0] == 'x'"
                                + " && ctx.argCount == 1"
                                + " && ctx.returnValue == 'orig'"
                                + " && ctx.returnValueOverrideCount == 0"
                                + " && ctx.returnValueOverridden == false"
                                + " && ctx.thrown != null"
                                + " && ctx.ruleContext != null"
                                + " && ctx.rule.getRuleId() == 'all-props'"
                                + " && ctx.currentUser == 'alice' ? 'matched' : 'mismatch'"));
        JexlRuleHandler allPropsHandler = JexlRuleHandler.compile(allPropsRule, engine);
        List<String> audits = new ArrayList<>();
        try (io.byterules.bootstrap.RuleContext ignored = io.byterules.bootstrap.RuleContext.open().withUser("alice")) {
            for (int i = 0; i < 3; i++) {
                InvocationContext ctx = new InvocationContext(
                        "App#op", String.class, receiver, new Object[]{"x"}, "orig", failure, audits::add);
                RuleDispatcher.invokeExit(allPropsHandler, ctx);
            }
        }
        assertEquals(3, audits.size());
        for (String msg : audits) {
            assertTrue(msg.endsWith("matched"), msg);
        }

        // ctx.setReturnValue(...) updates fluent returnValue / override properties;
        // JEXL 3.7.1's default features reject direct global property assignment (ctx.returnValue = ...)
        Path assignScript = tempDir.resolve("assign-ret.jexl");
        java.nio.file.Files.write(assignScript,
                "ctx.returnValue = 'REDACTED'; return null;".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition assignReturnRule = new RuleDefinition(
                "test-bundle", "assign-ret", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, "redacted",
                HandlerSource.jexlScript("assign-ret.jexl", assignScript));
        assertThrows(RuleCompilationException.class, () -> JexlRuleHandler.compile(assignReturnRule, engine));

        Path setterScript = tempDir.resolve("setter-ret.jexl");
        java.nio.file.Files.write(setterScript,
                "ctx.setReturnValue('REDACTED'); return ctx.returnValue == 'REDACTED' && ctx.returnValueOverridden && ctx.returnValueOverrideCount == 1;"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition setterRule = new RuleDefinition(
                "test-bundle", "setter-ret", true, target,
                RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.INJECT, "redacted",
                HandlerSource.jexlScript("setter-ret.jexl", setterScript));
        InvocationContext assignCtx = new InvocationContext("App#op", null, new Object[0], "secret", null, audits::add);
        RuleDispatcher.invokeExit(JexlRuleHandler.compile(setterRule, engine), assignCtx);
        assertEquals("REDACTED", assignCtx.returnValue());
        assertTrue(assignCtx.isReturnValueOverridden());
        assertEquals(1, assignCtx.returnValueOverrideCount());

        // Void action methods (ctx.enforce) are not exposed as properties
        RuleDefinition enforceAsProp = new RuleDefinition(
                "test-bundle", "enforce-prop", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK, "blocked",
                HandlerSource.jexlExpr("ctx.enforce"));
        JexlRuleHandler enforceAsPropHandler = JexlRuleHandler.compile(enforceAsProp, engine);
        assertThrows(JexlException.class, () ->
                RuleDispatcher.invokeEnter(enforceAsPropHandler, new InvocationContext("App#op", null, new Object[0])));

        // Map key lookups (map.ssn, map.size) remain unaffected
        java.util.Map<String, Object> payload = new java.util.LinkedHashMap<String, Object>();
        payload.put("ssn", "123-45-6789");
        payload.put("size", "large");
        RuleDefinition mapLookupRule = new RuleDefinition(
                "test-bundle", "map-prop", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "ok",
                HandlerSource.jexlExpr("arg0.ssn == '123-45-6789' && arg0.size == 'large' ? 'map-ok' : ''"));
        audits.clear();
        InvocationContext mapCtx = new InvocationContext("App#op", null, new Object[]{payload}, null, null, audits::add);
        RuleDispatcher.invokeEnter(JexlRuleHandler.compile(mapLookupRule, engine), mapCtx);
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("map-ok"), audits.get(0));
    }

    @Test
    void validatesVariablesAtCompileTimeForScriptsAndAllowedStaticPrefixes(@TempDir Path tempDir) throws Throwable {
        TargetMatcherSpec target = new TargetMatcherSpec(
                Collections.singletonList("com.example.App"), null, "op");

        // Unbound root variable in .jexl script fails at compile time with DiagnosticParser prefix
        Path badScript = tempDir.resolve("bad-var.jexl");
        java.nio.file.Files.write(badScript,
                "var ok = arg0;\nreturn agr0 == 'bad';".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition badScriptRule = new RuleDefinition(
                "test-bundle", "bad-script", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.BLOCK, "blocked",
                HandlerSource.jexlScript("bad-var.jexl", badScript));
        RuleCompilationException scriptEx = assertThrows(
                RuleCompilationException.class, () -> JexlRuleHandler.compile(badScriptRule, engine));
        assertTrue(scriptEx.getMessage().contains("Failed to compile JEXL script '"), scriptEx.getMessage());
        assertTrue(scriptEx.getMessage().contains("for rule 'test-bundle:bad-script': Unknown JEXL variable 'agr0'"),
                scriptEx.getMessage());

        // Local var declarations in scripts pass compile-time validation and execute cleanly
        Path goodScript = tempDir.resolve("local-var.jexl");
        java.nio.file.Files.write(goodScript,
                "var copied = arg0;\nif (copied == 'flag') { return 'flagged'; }\nreturn null;"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        RuleDefinition goodScriptRule = new RuleDefinition(
                "test-bundle", "local-var", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "audit",
                HandlerSource.jexlScript("local-var.jexl", goodScript));
        List<String> audits = new ArrayList<>();
        RuleDispatcher.invokeEnter(
                JexlRuleHandler.compile(goodScriptRule, engine),
                new InvocationContext("App#op", null, new Object[]{"flag"}, null, null, audits::add));
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("flagged"), audits.get(0));

        // jexl_allow static helper chain is rejected without allowlist, permitted with wildcard or exact class
        RuleDefinition staticCallRule = new RuleDefinition(
                "test-bundle", "static-call", true, target,
                RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "ok",
                HandlerSource.jexlExpr("com.acme.Helper.check(arg0)"));
        assertThrows(RuleCompilationException.class, () -> JexlRuleHandler.compile(staticCallRule, engine));
        JexlRuleHandler.compile(staticCallRule, engine, Collections.singletonList("com.acme.*"));
        JexlRuleHandler.compile(staticCallRule, engine, Collections.singletonList("com.acme.Helper"));
    }
}
