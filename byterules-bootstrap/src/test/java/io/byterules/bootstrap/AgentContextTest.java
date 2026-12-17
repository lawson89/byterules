package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentContextTest {

    @BeforeEach
    @AfterEach
    void cleanUp() {
        AgentContext.clearAll();
    }

    @Test
    void userConvenienceMethodsAndUserKeyInterop() {
        assertNull(AgentContext.getUser());
        assertEquals("anonymous", AgentContext.getUserOrDefault("anonymous"));

        AgentContext.setUser("alice");
        assertEquals("alice", AgentContext.getUser());
        assertEquals("alice", AgentContext.get(AgentContext.USER_KEY));
        assertEquals("alice", AgentContext.getUserOrDefault("anonymous"));

        AgentContext.setUser("   ");
        assertNull(AgentContext.getUser());
        assertFalse(AgentContext.containsKey(AgentContext.USER_KEY));

        AgentContext.put(AgentContext.USER_KEY, "bob");
        assertEquals("bob", AgentContext.getUser());

        AgentContext.setUser(null);
        assertNull(AgentContext.getUser());

        AgentContext.put(AgentContext.USER_KEY, 12345);
        assertEquals("12345", AgentContext.getUser());
    }

    @Test
    void perThreadKeyValueCrudTypedGetAndSnapshot() {
        assertNull(AgentContext.get("missing"));
        assertNull(AgentContext.get(null));
        assertNull(AgentContext.get("  "));
        assertFalse(AgentContext.containsKey("missing"));
        assertFalse(AgentContext.containsKey(null));
        assertEquals("fallback", AgentContext.getOrDefault("missing", "fallback"));
        assertTrue(AgentContext.snapshot().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> AgentContext.put(null, "val"));
        assertThrows(IllegalArgumentException.class, () -> AgentContext.put("   ", "val"));
        assertThrows(IllegalArgumentException.class, () -> AgentContext.get("missing", null));

        List<String> roles = Arrays.asList("ADMIN", "AUDITOR");
        assertNull(AgentContext.put("roles", roles));
        assertNull(AgentContext.put("tenantId", 42));
        assertTrue(AgentContext.containsKey("roles"));
        assertEquals(roles, AgentContext.get("roles"));
        assertEquals(Integer.valueOf(42), AgentContext.get("tenantId", Integer.class));
        assertEquals(Integer.valueOf(42), AgentContext.getOrDefault("tenantId", Integer.valueOf(0)));
        assertThrows(ClassCastException.class, () -> AgentContext.get("tenantId", String.class));

        Map<String, Object> snap = AgentContext.snapshot();
        assertEquals(2, snap.size());
        assertThrows(UnsupportedOperationException.class, () -> snap.put("extra", "nope"));

        // Null value removes key
        assertEquals(Integer.valueOf(42), AgentContext.put("tenantId", null));
        assertFalse(AgentContext.containsKey("tenantId"));
        assertNull(AgentContext.get("tenantId"));

        // Remove last key cleans up map
        assertEquals(roles, AgentContext.remove("roles"));
        assertFalse(AgentContext.containsKey("roles"));
        assertTrue(AgentContext.snapshot().isEmpty());
        assertNull(AgentContext.remove(null));
    }

    @Test
    void scopeIsolatesDistinctKeysRestoresNestedAndIsIdempotent() {
        AgentContext.put("tenant", "acme");

        try (AgentContext.Scope outerUser = AgentContext.withUser("alice")) {
            assertEquals("alice", AgentContext.getUser());
            assertEquals("acme", AgentContext.get("tenant"));

            try (AgentContext.Scope innerUser = AgentContext.withUser("bob");
                 AgentContext.Scope requestScope = AgentContext.with("requestId", "req-99")) {
                assertEquals("bob", AgentContext.getUser());
                assertEquals("req-99", AgentContext.get("requestId"));
                assertEquals("acme", AgentContext.get("tenant"));

                requestScope.close();
                requestScope.close();
                assertNull(AgentContext.get("requestId"));
                assertEquals("bob", AgentContext.getUser());

                innerUser.close();
                innerUser.close();
                assertEquals("alice", AgentContext.getUser());
            }

            assertEquals("alice", AgentContext.getUser());
            assertNull(AgentContext.get("requestId"));
            assertEquals("acme", AgentContext.get("tenant"));

            outerUser.close();
            outerUser.close();
        }

        assertNull(AgentContext.getUser());
        assertEquals("acme", AgentContext.get("tenant"));
    }

    @Test
    void clearPreservesGlobalStateAndClearAllClearsBoth() {
        AgentContext.setUser("alice");
        AgentContext.putGlobal("rateLimit", Integer.valueOf(100));

        AgentContext.clear();
        assertNull(AgentContext.getUser());
        assertEquals(Integer.valueOf(100), AgentContext.getGlobal("rateLimit", Integer.class));

        AgentContext.setUser("bob");
        AgentContext.clearAll();
        assertNull(AgentContext.getUser());
        assertNull(AgentContext.getGlobal("rateLimit"));
        assertTrue(AgentContext.globalSnapshot().isEmpty());
    }

    @Test
    void globalStoreOperationsAndTypedValidation() {
        assertThrows(IllegalArgumentException.class, () -> AgentContext.putGlobal(null, "v"));
        assertThrows(IllegalArgumentException.class, () -> AgentContext.putGlobal(" ", "v"));
        assertThrows(IllegalArgumentException.class, () -> AgentContext.putGlobalIfAbsent("", "v"));
        assertThrows(IllegalArgumentException.class, () -> AgentContext.computeGlobal("k", null));
        assertThrows(IllegalArgumentException.class, () -> AgentContext.getGlobal("k", null));

        assertNull(AgentContext.putGlobalIfAbsent("mode", "strict"));
        assertEquals("strict", AgentContext.putGlobalIfAbsent("mode", "permissive"));
        assertEquals("strict", AgentContext.getGlobal("mode", String.class));
        assertThrows(ClassCastException.class, () -> AgentContext.getGlobal("mode", Integer.class));

        assertEquals("default", AgentContext.getGlobalOrDefault("missing", "default"));
        assertTrue(AgentContext.containsGlobalKey("mode"));
        assertFalse(AgentContext.containsGlobalKey(null));

        Map<String, Object> globalSnap = AgentContext.globalSnapshot();
        assertEquals("strict", globalSnap.get("mode"));
        assertThrows(UnsupportedOperationException.class, () -> globalSnap.put("x", "y"));

        assertEquals("strict", AgentContext.putGlobal("mode", null));
        assertFalse(AgentContext.containsGlobalKey("mode"));
        assertNull(AgentContext.removeGlobal(null));
    }

    @Test
    void threadIsolationAndConcurrentGlobalAtomicUpdates() throws Exception {
        AgentContext.setUser("main-user");
        AgentContext.putGlobal("counter", Integer.valueOf(0));

        ExecutorService executor = Executors.newFixedThreadPool(4);
        int workers = 4;
        int incrementsPerWorker = 250;
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch workersActive = new CountDownLatch(workers);
        CountDownLatch releaseWorkers = new CountDownLatch(1);
        try {
            List<Future<String>> futures = new java.util.ArrayList<Future<String>>();
            for (int i = 0; i < workers; i++) {
                final int workerId = i;
                futures.add(executor.submit(new Callable<String>() {
                    @Override
                    public String call() throws Exception {
                        startGate.await(5, TimeUnit.SECONDS);
                        try (AgentContext.Scope scope = AgentContext.withUser("worker-" + workerId)) {
                            for (int j = 0; j < incrementsPerWorker; j++) {
                                AgentContext.computeGlobal("counter", (k, existing) -> {
                                    if (existing == null) {
                                        return Integer.valueOf(1);
                                    }
                                    return Integer.valueOf(((Integer) existing).intValue() + 1);
                                });
                            }
                            workersActive.countDown();
                            releaseWorkers.await(5, TimeUnit.SECONDS);
                            return AgentContext.getUser();
                        }
                    }
                }));
            }

            startGate.countDown();
            assertTrue(workersActive.await(5, TimeUnit.SECONDS));
            assertEquals("main-user", AgentContext.getUser());
            releaseWorkers.countDown();

            for (int i = 0; i < workers; i++) {
                assertEquals("worker-" + i, futures.get(i).get(5, TimeUnit.SECONDS));
            }
            assertEquals("main-user", AgentContext.getUser());
            assertEquals(Integer.valueOf(workers * incrementsPerWorker), AgentContext.getGlobal("counter", Integer.class));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void fluentChainedScopesCleanUpCompletelyOnClose() {
        try (AgentContext.Scope scope = AgentContext.openScope()
                .withUser("alice")
                .with("requestId", "req-42")
                .with("role", "ADMIN")) {
            assertEquals("alice", AgentContext.getUser());
            assertEquals("req-42", AgentContext.get("requestId"));
            assertEquals("ADMIN", AgentContext.get("role"));
        }
        assertTrue(AgentContext.snapshot().isEmpty());

        try (AgentContext.Scope scope = AgentContext.withUser("alice").with("requestId", "req-43")) {
            assertEquals("alice", AgentContext.getUser());
            assertEquals("req-43", AgentContext.get("requestId"));
        }
        assertTrue(AgentContext.snapshot().isEmpty());

        try (AgentContext.Scope scope = AgentContext.with("requestId", "req-44").withUser("bob")) {
            assertEquals("req-44", AgentContext.get("requestId"));
            assertEquals("bob", AgentContext.getUser());
        }
        assertTrue(AgentContext.snapshot().isEmpty());
    }

    @Test
    void openScopePopulatedInBlockCleansUpDirectMutationsAndRestoresPriorSnapshot() {
        AgentContext.setUser("outer-user");
        AgentContext.put("tenant", "acme");

        try (AgentContext.Scope scope = AgentContext.openScope()) {
            scope.withUser("inner-user")
                 .with("requestId", "req-77");
            AgentContext.put("temp", Integer.valueOf(123));
            AgentContext.remove("tenant");

            assertEquals("inner-user", AgentContext.getUser());
            assertEquals("req-77", AgentContext.get("requestId"));
            assertEquals(Integer.valueOf(123), AgentContext.get("temp", Integer.class));
            assertFalse(AgentContext.containsKey("tenant"));

            AgentContext.clear();
            assertTrue(AgentContext.snapshot().isEmpty());
        }

        assertEquals("outer-user", AgentContext.getUser());
        assertEquals("acme", AgentContext.get("tenant"));
        assertFalse(AgentContext.containsKey("requestId"));
        assertFalse(AgentContext.containsKey("temp"));
    }

    @Test
    void scopeWithBlankOrNullUserRemovesUserAndRestoresPriorUser() {
        AgentContext.setUser("alice");

        try (AgentContext.Scope scope = AgentContext.openScope().withUser(null)) {
            assertNull(AgentContext.getUser());
            assertFalse(AgentContext.containsKey(AgentContext.USER_KEY));
        }
        assertEquals("alice", AgentContext.getUser());

        try (AgentContext.Scope scope = AgentContext.openScope().withUser("   ")) {
            assertNull(AgentContext.getUser());
            assertFalse(AgentContext.containsKey(AgentContext.USER_KEY));
        }
        assertEquals("alice", AgentContext.getUser());
    }

    @Test
    void midChainInvalidKeyRollsBackPriorChainedWrites() {
        assertThrows(IllegalArgumentException.class, () ->
                AgentContext.openScope().withUser("alice").with("requestId", "req-1").with(null, "bad"));
        assertTrue(AgentContext.snapshot().isEmpty());

        assertThrows(IllegalArgumentException.class, () ->
                AgentContext.withUser("alice").with("   ", "bad"));
        assertTrue(AgentContext.snapshot().isEmpty());

        AgentContext.setUser("existing");
        AgentContext.put("tenant", "acme");
        assertThrows(IllegalArgumentException.class, () ->
                AgentContext.openScope().withUser("override").with("extra", "val").with("", "bad"));
        assertEquals("existing", AgentContext.getUser());
        assertEquals("acme", AgentContext.get("tenant"));
        assertFalse(AgentContext.containsKey("extra"));
    }

    @Test
    void closedScopeThrowsIllegalStateExceptionWithoutMutatingContext() {
        AgentContext.Scope scope = AgentContext.openScope().withUser("alice");
        scope.close();
        assertTrue(AgentContext.snapshot().isEmpty());

        assertThrows(IllegalStateException.class, () -> scope.with("requestId", "req-99"));
        assertThrows(IllegalStateException.class, () -> scope.withUser("bob"));
        assertTrue(AgentContext.snapshot().isEmpty());
    }
}
