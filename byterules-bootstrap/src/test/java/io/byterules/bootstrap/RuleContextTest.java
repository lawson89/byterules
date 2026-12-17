package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleContextTest {

    @BeforeEach
    @AfterEach
    void cleanUp() {
        RuleContext.current().clear();
        RuleContext.clearGlobal();
    }

    @Test
    void scopedInstanceApiAndValidation() {
        try (RuleContext ctx = RuleContext.open()) {
            assertNull(ctx.put("requestId", "req-1"));
            assertEquals("req-1", ctx.put("requestId", "req-2"));
            assertEquals("req-2", ctx.get("requestId"));
            assertEquals("req-2", ctx.get("requestId", String.class));
            assertEquals("fallback", ctx.getOrDefault("missing", "fallback"));
            assertTrue(ctx.containsKey("requestId"));

            // Null value removes key
            assertEquals("req-2", ctx.put("requestId", null));
            assertFalse(ctx.containsKey("requestId"));
            assertNull(ctx.get("requestId"));

            // Validation errors
            assertThrows(IllegalArgumentException.class, () -> ctx.put(null, "v"));
            assertThrows(IllegalArgumentException.class, () -> ctx.put("   ", "v"));
            assertThrows(IllegalArgumentException.class, () -> ctx.get("requestId", null));

            ctx.put("count", Integer.valueOf(42));
            ClassCastException castEx = assertThrows(
                    ClassCastException.class,
                    () -> ctx.get("count", String.class));
            assertTrue(castEx.getMessage().contains("count"));
            assertTrue(castEx.getMessage().contains("java.lang.Integer"));
            assertTrue(castEx.getMessage().contains("java.lang.String"));

            // User helpers including null/blank/non-String values
            assertNull(ctx.getUser());
            assertEquals("anon", ctx.getUserOrDefault("anon"));
            ctx.setUser("alice");
            assertEquals("alice", ctx.getUser());
            assertEquals("alice", ctx.getUserOrDefault("anon"));
            ctx.setUser("   ");
            assertNull(ctx.getUser());
            ctx.put(RuleContext.USER_KEY, Integer.valueOf(99));
            assertEquals("99", ctx.getUser());
            ctx.setUser(null);
            assertNull(ctx.getUser());

            // Snapshot is unmodifiable copy
            ctx.put("tenant", "acme");
            Map<String, Object> snap = ctx.snapshot();
            assertEquals("acme", snap.get("tenant"));
            assertThrows(UnsupportedOperationException.class, () -> snap.put("x", "y"));

            assertEquals("acme", ctx.remove("tenant"));
            assertNull(ctx.remove(" "));
            assertFalse(ctx.containsKey("tenant"));

            ctx.put("temp", "val");
            ctx.clear();
            assertTrue(ctx.snapshot().isEmpty());
        }
        assertTrue(RuleContext.current().snapshot().isEmpty());
    }

    @Test
    void fluentChainingAndUserRestoration() {
        RuleContext.current().setUser("outerUser");
        RuleContext.current().put("env", "prod");

        try (RuleContext ctx = RuleContext.open()
                .withUser("alice")
                .with("requestId", "req-42")
                .with("role", "ADMIN")) {
            assertEquals("alice", ctx.getUser());
            assertEquals("req-42", ctx.get("requestId"));
            assertEquals("ADMIN", ctx.get("role"));
            assertEquals("prod", ctx.get("env"));

            try (RuleContext clearedUserCtx = RuleContext.open().withUser(null)) {
                assertNull(clearedUserCtx.getUser());
            }
            assertEquals("alice", ctx.getUser());

            try (RuleContext blankUserCtx = RuleContext.open().withUser("   ")) {
                assertNull(blankUserCtx.getUser());
            }
            assertEquals("alice", ctx.getUser());
        }

        assertEquals("outerUser", RuleContext.current().getUser());
        assertEquals("prod", RuleContext.current().get("env"));
        assertFalse(RuleContext.current().containsKey("requestId"));
        assertFalse(RuleContext.current().containsKey("role"));
    }

    @Test
    void nestedScopesRestoreExactPriorStateEvenWithCurrentMutations() {
        try (RuleContext outer = RuleContext.open().withUser("alice").with("k1", "v1")) {
            try (RuleContext inner = RuleContext.open()) {
                RuleContext.current().put("k1", "overridden");
                RuleContext.current().put("k2", "innerOnly");
                RuleContext.current().remove(RuleContext.USER_KEY);
                assertNull(RuleContext.current().getUser());

                RuleContext.current().clear();
                assertTrue(RuleContext.current().snapshot().isEmpty());
            }

            assertEquals("alice", outer.getUser());
            assertEquals("v1", outer.get("k1"));
            assertFalse(outer.containsKey("k2"));
        }

        assertTrue(RuleContext.current().snapshot().isEmpty());
    }

    @Test
    void midChainExceptionRollsBackWithoutLeaking() {
        // Empty prior state
        assertThrows(IllegalArgumentException.class, () ->
                RuleContext.open()
                        .withUser("alice")
                        .with("requestId", "req-1")
                        .with(" ", "bad"));
        assertTrue(RuleContext.current().snapshot().isEmpty());
        assertNull(RuleContext.current().getUser());

        // Pre-existing prior state
        RuleContext.current().setUser("bob");
        RuleContext.current().put("trace", "t-100");
        assertThrows(IllegalArgumentException.class, () ->
                RuleContext.open()
                        .withUser("alice")
                        .with("trace", "t-200")
                        .with(null, "bad"));

        assertEquals("bob", RuleContext.current().getUser());
        assertEquals("t-100", RuleContext.current().get("trace"));
        assertEquals(2, RuleContext.current().snapshot().size());
    }

    @Test
    void closedContextGuardAndIdempotentCloseAndCurrentViewNoOpClose() {
        RuleContext ctx = RuleContext.open().withUser("alice");
        try (RuleContext inner = RuleContext.current()) {
            assertSame(RuleContext.current(), inner);
            assertEquals("alice", inner.getUser());
        }
        // Closing RuleContext.current() must not close the enclosing open() scope
        ctx.put("stillOpen", Boolean.TRUE);
        assertEquals(Boolean.TRUE, ctx.get("stillOpen"));

        ctx.close();
        ctx.close(); // idempotent

        assertThrows(IllegalStateException.class, () -> ctx.put("a", "b"));
        assertThrows(IllegalStateException.class, () -> ctx.with("a", "b"));
        assertThrows(IllegalStateException.class, () -> ctx.remove("stillOpen"));
        assertThrows(IllegalStateException.class, () -> ctx.clear());
        assertThrows(IllegalStateException.class, () -> ctx.setUser("bob"));
        assertThrows(IllegalStateException.class, () -> ctx.withUser("bob"));
    }

    @Test
    void unscopedCurrentViewReadWriteAndExplicitClear() {
        RuleContext current = RuleContext.current();
        current.put("k", "v");
        current.setUser("charlie");
        assertEquals("v", current.get("k"));
        assertEquals("charlie", current.getUser());

        current.clear();
        assertTrue(current.snapshot().isEmpty());
        assertNull(current.getUser());
    }

    @Test
    void multiThreadIsolationAndGlobalContextSharing() throws Exception {
        RuleContext.GlobalContext global = RuleContext.global();
        assertNull(global.put("mode", "strict"));
        assertEquals("strict", global.putIfAbsent("mode", "permissive"));
        assertEquals("strict", global.get("mode", String.class));
        assertEquals("fallback", global.getOrDefault("missing", "fallback"));
        assertTrue(global.containsKey("mode"));

        global.compute("counter", (k, v) -> {
            if (v == null) {
                return Integer.valueOf(1);
            }
            return Integer.valueOf(((Integer) v).intValue() + 1);
        });
        assertEquals(Integer.valueOf(1), global.get("counter"));

        int threadCount = 4;
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        try {
            List<Future<String>> futures = new ArrayList<Future<String>>();
            for (int i = 0; i < threadCount; i++) {
                final int idx = i;
                futures.add(executor.submit(new Callable<String>() {
                    @Override
                    public String call() throws Exception {
                        try (RuleContext ctx = RuleContext.open().withUser("user-" + idx).with("tid", Integer.valueOf(idx))) {
                            ready.countDown();
                            assertTrue(go.await(5, TimeUnit.SECONDS));
                            assertEquals("strict", RuleContext.global().get("mode"));
                            RuleContext.global().compute("counter", (k, v) -> {
                                if (v == null) {
                                    return Integer.valueOf(1);
                                }
                                return Integer.valueOf(((Integer) v).intValue() + 1);
                            });
                            return ctx.getUser() + ":" + ctx.get("tid", Integer.class);
                        }
                    }
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();

            for (int i = 0; i < threadCount; i++) {
                assertEquals("user-" + i + ":" + i, futures.get(i).get(5, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(Integer.valueOf(1 + threadCount), global.get("counter", Integer.class));
        assertNotNull(global.snapshot());
        assertEquals("strict", global.remove("mode"));
        assertFalse(global.containsKey("mode"));

        RuleContext.clearGlobal();
        assertTrue(global.snapshot().isEmpty());
    }
}
