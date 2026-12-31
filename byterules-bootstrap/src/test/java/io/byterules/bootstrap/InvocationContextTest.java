package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvocationContextTest {

    @BeforeEach
    @AfterEach
    void cleanUp() {
        RuleContext.current().clear();
        RuleContext.global().clear();
    }

    @Test
    void typedArgAccessAndNullArgsNormalization() {
        InvocationContext emptyCtx = new InvocationContext(null, null, null);
        assertEquals("", emptyCtx.signature());
        assertEquals(0, emptyCtx.argCount());
        assertThrows(IndexOutOfBoundsException.class, () -> emptyCtx.arg(0));

        InvocationContext ctx = new InvocationContext(
                "com.example.Service#call(String,Integer)",
                this,
                new Object[]{"hello", 42, null});

        assertEquals(3, ctx.argCount());
        String first = ctx.arg(0);
        Integer second = ctx.arg(1);
        Object third = ctx.arg(2);
        assertEquals("hello", first);
        assertEquals(Integer.valueOf(42), second);
        assertNull(third);

        assertThrows(IndexOutOfBoundsException.class, () -> ctx.arg(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> ctx.arg(3));
    }

    @Test
    void currentUserAndAuditFormatting() {
        List<String> messages = new ArrayList<>();
        AuditSink sink = messages::add;

        InvocationContext anonCtx = new InvocationContext(
                "java.sql.Statement#execute(String)",
                null,
                new Object[]{"SELECT 1"},
                null,
                null,
                sink);

        assertNull(anonCtx.currentUser());
        anonCtx.audit("SQL executed");
        anonCtx.audit((String) null);

        assertEquals(2, messages.size());
        assertTrue(messages.get(0).startsWith("[ByteRules][AUDIT]["));
        assertTrue(messages.get(0).contains("[user=anonymous]"));
        assertTrue(messages.get(0).contains("[java.sql.Statement#execute(String)] SQL executed"));
        assertTrue(messages.get(1).endsWith("[java.sql.Statement#execute(String)] "));

        try (RuleContext scope = RuleContext.open().withUser("admin")) {
            assertEquals("admin", anonCtx.currentUser());
            anonCtx.audit("Blocked query");
        }

        assertEquals(3, messages.size());
        assertTrue(messages.get(2).contains("[user=admin]"));
        assertTrue(messages.get(2).contains("[java.sql.Statement#execute(String)] Blocked query"));
    }

    @Test
    void ruleContextBridgeDelegatesToCurrentThreadRuleContext() {
        InvocationContext ctx = new InvocationContext("com.example.Auth#login()", null, new Object[0]);

        assertSame(RuleContext.current(), ctx.ruleContext());

        try (RuleContext rc = RuleContext.open().withUser("alice").with("clientIp", "10.0.0.5")) {
            assertEquals("alice", ctx.currentUser());
            assertEquals("alice", ctx.ruleContext().getUser());
            assertEquals("10.0.0.5", ctx.ruleContext().get("clientIp", String.class));

            ctx.ruleContext().put("role", "USER");
            assertEquals("USER", rc.get("role"));
        }

        assertNull(ctx.currentUser());
        assertFalse(ctx.ruleContext().containsKey("clientIp"));
    }

    @Test
    void structuredAuditEventAndEnforceSemantics() {
        List<AuditEvent> events = new ArrayList<>();
        List<String> formattedMessages = new ArrayList<>();
        AuditSink sink = new AuditSink() {
            @Override
            public void audit(String message) {
                formattedMessages.add(message);
            }

            @Override
            public void audit(AuditEvent event) {
                events.add(event);
                AuditSink.super.audit(event);
            }
        };

        AuditEvent explicit = new AuditEvent(
                Instant.parse("2026-01-01T00:00:00Z"),
                "sec-bundle",
                "no-exec",
                "BLOCK",
                "java.lang.Runtime#exec",
                "bob",
                "Blocked shell");
        assertEquals("sec-bundle:no-exec", explicit.getQualifiedRuleId());
        assertEquals("[ByteRules][BLOCK][2026-01-01T00:00:00Z][rule=sec-bundle:no-exec][user=bob][java.lang.Runtime#exec] Blocked shell",
                explicit.format());

        InvocationContext ctx = new InvocationContext(
                "com.example.App#run", String.class, null, new Object[0], null, null, sink);
        assertSame(String.class, ctx.targetClass());

        RuleMetadata auditMeta = new RuleMetadata("b1", "r-audit", "AUDIT", "Default audit msg");
        ctx.setCurrentRule(auditMeta);
        ctx.enforce();
        assertEquals(1, events.size());
        assertEquals("AUDIT", events.get(0).getAction());
        assertEquals("b1:r-audit", events.get(0).getQualifiedRuleId());
        assertEquals("Default audit msg", events.get(0).getMessage());
        assertTrue(formattedMessages.get(0).contains("[rule=b1:r-audit]"));

        RuleMetadata injectMeta = new RuleMetadata("b1", "r-inject", "INJECT", "Default inject msg");
        ctx.setCurrentRule(injectMeta);
        ctx.enforce("Custom inject");
        assertEquals(2, events.size());
        assertEquals("INJECT", events.get(1).getAction());
        assertEquals("Custom inject", events.get(1).getMessage());

        RuleMetadata blockMeta = new RuleMetadata("b1", "r-block", "BLOCK", "Blocked by rule");
        ctx.setCurrentRule(blockMeta);
        RuleBlockedException blocked = assertThrows(RuleBlockedException.class, ctx::enforce);
        assertTrue(blocked instanceof SecurityException);
        assertEquals("b1", blocked.getBundleId());
        assertEquals("r-block", blocked.getRuleId());
        assertEquals("b1:r-block", blocked.getQualifiedRuleId());
        assertEquals("Blocked by rule", blocked.getMessage());
        assertEquals(3, events.size());
        assertEquals("BLOCK", events.get(2).getAction());
    }

    @Test
    void nullSafeArgumentAccessorsAndAbstractRuleHandler() throws Throwable {
        InvocationContext empty = new InvocationContext("sig", null, null);
        assertFalse(empty.hasArgs(1));
        assertTrue(empty.hasArgs(0));
        assertNull(empty.argOrNull(0));
        assertNull(empty.argOrNull(-1));
        assertEquals("", empty.argString(0));
        assertEquals("", empty.argStringLower(0));
        assertNull(empty.argAs(0, String.class));
        assertEquals(42L, empty.argLong(0, 42L));
        assertEquals(3.5, empty.argDouble(0, 3.5));

        InvocationContext ctx = new InvocationContext(
                "sig", null, new Object[]{"HelloWorld", 250, " 99 ", "12.75", "not-a-num", null});
        assertTrue(ctx.hasArgs(6));
        assertFalse(ctx.hasArgs(7));
        assertEquals("HelloWorld", ctx.argOrNull(0));
        assertEquals("HelloWorld", ctx.argString(0));
        assertEquals("helloworld", ctx.argStringLower(0));
        assertEquals("HelloWorld", ctx.argAs(0, String.class));
        assertNull(ctx.argAs(0, Integer.class));
        assertNull(ctx.argAs(0, null));
        assertEquals(250L, ctx.argLong(1, -1L));
        assertEquals(99L, ctx.argLong(2, -1L));
        assertEquals(-1L, ctx.argLong(4, -1L));
        assertEquals(250.0, ctx.argDouble(1, -1.0));
        assertEquals(12.75, ctx.argDouble(3, -1.0));
        assertEquals(-1.0, ctx.argDouble(4, -1.0));
        assertEquals("", ctx.argString(5));
        assertEquals("", ctx.argStringLower(5));

        List<String> audits = new ArrayList<>();
        RuleMetadata meta = new RuleMetadata("b", "r", "BLOCK", "default");
        AbstractRuleHandler handler = new AbstractRuleHandler() {
            @Override
            public void onEnter(InvocationContext c) {
                audit(c, "seen:" + argStringLower(c, 0) + ":" + argLong(c, 1, 0L) + ":" + argDouble(c, 3, 0.0));
                if (argAs(c, 1, Integer.class) != null && argDouble(c, 3, 0.0) > 10.0) {
                    enforce(c, "blocked:" + argOrNull(c, 0));
                }
            }
        };
        assertNull(handler.metadata());
        InvocationContext blockCtx = new InvocationContext(
                "sig", null, new Object[]{"User", 5, null, "15.5"}, "retVal", null, audits::add);
        blockCtx.setCurrentRule(meta);
        assertEquals("retVal", blockCtx.returnValueAs(String.class));
        assertNull(blockCtx.returnValueAs(Integer.class));
        assertNull(blockCtx.returnValueAs(null));
        assertEquals(0, blockCtx.returnValueOverrideCount());
        blockCtx.setReturnValue("updated");
        assertEquals(1, blockCtx.returnValueOverrideCount());
        assertTrue(blockCtx.isReturnValueOverridden());

        AbstractRuleHandler exitHelperHandler = new AbstractRuleHandler() {
            @Override
            public void onExit(InvocationContext c) {
                String val = returnValueAs(c, String.class);
                if (val != null) {
                    enforce(c);
                }
            }
        };
        blockCtx.setCurrentRule(new RuleMetadata("b", "r2", "AUDIT", "audit-default"));
        exitHelperHandler.onExit(blockCtx);
        assertEquals(1, audits.size());
        assertTrue(audits.get(0).endsWith("audit-default"));

        audits.clear();
        blockCtx.setCurrentRule(meta);
        RuleBlockedException ex = assertThrows(RuleBlockedException.class, () -> handler.onEnter(blockCtx));
        assertEquals("blocked:User", ex.getMessage());
        assertEquals(2, audits.size());
        assertTrue(audits.get(0).endsWith("seen:user:5:15.5"));
    }

    @Test
    void enforceStillThrowsRuleBlockedExceptionWhenCustomAuditSinkThrows() {
        AuditSink throwingSink = new AuditSink() {
            @Override
            public void audit(String message) {
                throw new RuntimeException("sink string boom");
            }

            @Override
            public void audit(AuditEvent event) {
                throw new RuntimeException("sink event boom");
            }
        };
        InvocationContext ctx = new InvocationContext(
                "com.example.App#run", String.class, null, new Object[0], null, null, throwingSink);
        ctx.setCurrentRule(new RuleMetadata("b1", "r1", RuleMetadata.ACTION_BLOCK, "denied"));

        RuleBlockedException ex = assertThrows(RuleBlockedException.class, () -> ctx.enforce("denied by policy"));
        assertEquals("b1", ex.getBundleId());
        assertEquals("r1", ex.getRuleId());
        assertEquals("denied by policy", ex.getMessage());
    }

    @Test
    void concreteNonGenericCollectionAndReturnStringAccessors() throws Throwable {
        Map<String, Object> sampleMap = Collections.singletonMap("k", "v");
        List<String> sampleList = Arrays.asList("a", "b");

        InvocationContext ctx = new InvocationContext(
                "sig", null, new Object[]{sampleMap, sampleList, "not-a-collection", null}, 42, null);
        assertSame(sampleMap, ctx.argMap(0));
        assertNull(ctx.argMap(1));
        assertNull(ctx.argMap(2));
        assertNull(ctx.argMap(3));
        assertNull(ctx.argMap(9));

        assertSame(sampleList, ctx.argList(1));
        assertNull(ctx.argList(0));
        assertNull(ctx.argList(2));
        assertNull(ctx.argList(3));
        assertNull(ctx.argList(-1));

        assertEquals("42", ctx.returnString());
        assertNull(ctx.returnMap());
        assertNull(ctx.returnList());

        ctx.setReturnValue(sampleMap);
        assertSame(sampleMap, ctx.returnMap());
        assertNull(ctx.returnList());
        assertEquals("{k=v}", ctx.returnString());

        ctx.setReturnValue(sampleList);
        assertSame(sampleList, ctx.returnList());
        assertNull(ctx.returnMap());

        ctx.setReturnValue(null);
        assertEquals("", ctx.returnString());
        assertNull(ctx.returnMap());
        assertNull(ctx.returnList());

        final Map<?, ?>[] capturedArgMap = new Map<?, ?>[1];
        final List<?>[] capturedArgList = new List<?>[1];
        final String[] capturedReturnString = new String[1];
        final Map<?, ?>[] capturedReturnMap = new Map<?, ?>[1];
        final List<?>[] capturedReturnList = new List<?>[1];

        AbstractRuleHandler handler = new AbstractRuleHandler() {
            @Override
            public void onEnter(InvocationContext c) {
                capturedArgMap[0] = argMap(c, 0);
                capturedArgList[0] = argList(c, 1);
                capturedReturnString[0] = returnString(c);
                capturedReturnMap[0] = returnMap(c);
                capturedReturnList[0] = returnList(c);
            }
        };

        handler.onEnter(null);
        assertNull(capturedArgMap[0]);
        assertNull(capturedArgList[0]);
        assertEquals("", capturedReturnString[0]);
        assertNull(capturedReturnMap[0]);
        assertNull(capturedReturnList[0]);

        InvocationContext mapRetCtx = new InvocationContext(
                "sig", null, new Object[]{sampleMap, sampleList}, sampleMap, null);
        handler.onEnter(mapRetCtx);
        assertSame(sampleMap, capturedArgMap[0]);
        assertSame(sampleList, capturedArgList[0]);
        assertEquals("{k=v}", capturedReturnString[0]);
        assertSame(sampleMap, capturedReturnMap[0]);
        assertNull(capturedReturnList[0]);

        InvocationContext listRetCtx = new InvocationContext(
                "sig", null, new Object[]{sampleMap, sampleList}, sampleList, null);
        handler.onEnter(listRetCtx);
        assertSame(sampleList, capturedReturnList[0]);
        assertNull(capturedReturnMap[0]);
    }
}
