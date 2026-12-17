package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
        RuleContext.clearGlobal();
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
        List<String> messages = new ArrayList<String>();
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
        anonCtx.audit(null);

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
    void returnValueOverrideTracking() {
        InvocationContext ctx = new InvocationContext(
                "com.example.Repo#find()",
                null,
                new Object[0],
                "original",
                null);

        assertEquals("original", ctx.returnValue());
        assertFalse(ctx.isReturnValueOverridden());

        ctx.setReturnValue("patched");
        assertTrue(ctx.isReturnValueOverridden());
        assertEquals("patched", ctx.returnValue());
    }
}
