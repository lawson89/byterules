package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvocationContextTest {

    @BeforeEach
    @AfterEach
    void cleanUp() {
        AgentContext.clearAll();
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

        try (AgentContext.Scope scope = AgentContext.withUser("admin")) {
            assertEquals("admin", anonCtx.currentUser());
            anonCtx.audit("Blocked query");
        }

        assertEquals(3, messages.size());
        assertTrue(messages.get(2).contains("[user=admin]"));
        assertTrue(messages.get(2).contains("[java.sql.Statement#execute(String)] Blocked query"));
    }

    @Test
    void perThreadAndGlobalContextDelegation() {
        InvocationContext ctx = new InvocationContext("com.example.Auth#login()", null, new Object[0]);

        ctx.setCurrentUser("alice");
        assertEquals("alice", AgentContext.getUser());
        assertEquals("alice", ctx.currentUser());

        ctx.put("clientIp", "10.0.0.5");
        assertEquals("10.0.0.5", ctx.get("clientIp"));
        assertEquals("10.0.0.5", ctx.get("clientIp", String.class));
        assertEquals("default", ctx.getOrDefault("missing", "default"));
        assertTrue(ctx.containsKey("clientIp"));

        Map<String, Object> localSnap = ctx.contextSnapshot();
        assertEquals("10.0.0.5", localSnap.get("clientIp"));
        assertEquals("10.0.0.5", ctx.remove("clientIp"));
        assertFalse(ctx.containsKey("clientIp"));

        assertNull(ctx.putGlobal("featureEnabled", Boolean.TRUE));
        assertEquals(Boolean.TRUE, ctx.putGlobalIfAbsent("featureEnabled", Boolean.FALSE));
        assertEquals(Boolean.TRUE, ctx.getGlobal("featureEnabled", Boolean.class));
        assertEquals("fallback", ctx.getGlobalOrDefault("absent", "fallback"));
        assertTrue(ctx.containsGlobalKey("featureEnabled"));

        ctx.computeGlobal("hits", (k, v) -> {
            if (v == null) {
                return Integer.valueOf(1);
            }
            return Integer.valueOf(((Integer) v).intValue() + 1);
        });
        assertEquals(Integer.valueOf(1), ctx.getGlobal("hits"));
        assertEquals(2, ctx.globalContextSnapshot().size());
        assertEquals(Boolean.TRUE, ctx.removeGlobal("featureEnabled"));
        assertFalse(ctx.containsGlobalKey("featureEnabled"));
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
