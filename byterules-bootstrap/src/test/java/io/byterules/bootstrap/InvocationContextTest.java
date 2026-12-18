package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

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
        assertSame(RuleContext.current(), ctx.getRuleContext());

        try (RuleContext rc = RuleContext.open().withUser("alice").with("clientIp", "10.0.0.5")) {
            assertEquals("alice", ctx.currentUser());
            assertEquals("alice", ctx.ruleContext().getUser());
            assertEquals("10.0.0.5", ctx.getRuleContext().get("clientIp", String.class));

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
}
