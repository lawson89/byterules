package io.byterules.bootstrap;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleDispatcherTest {

    @BeforeEach
    @AfterEach
    void resetDispatcher() {
        RuleDispatcher.setRegistry(null);
        RuleDispatcher.setAuditSink(null);
        RuleDispatcher.clearAuditListeners();
        RuleContext.current().clear();
    }

    private static RuleRegistry mapRegistry(Map<String, List<RuleHandler>> map) {
        return (targetKey, ctx) -> map.getOrDefault(targetKey, Collections.emptyList());
    }

    @Test
    void recursionProtectionForOnEnterAndOnExit() throws Throwable {
        AtomicInteger enterCalls = new AtomicInteger(0);
        AtomicInteger exitCalls = new AtomicInteger(0);

        RuleHandler reentrantHandler = new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) throws Throwable {
                assertTrue(RuleDispatcher.isInAgent());
                enterCalls.incrementAndGet();
                RuleDispatcher.onEnter("target", null, "sig", null, new Object[0]);
                RuleDispatcher.onExit("target", null, "sig", null, new Object[0], "ignored", null);
            }

            @Override
            public void onExit(InvocationContext ctx) throws Throwable {
                assertTrue(RuleDispatcher.isInAgent());
                exitCalls.incrementAndGet();
                RuleDispatcher.onEnter("target", null, "sig", null, new Object[0]);
                RuleDispatcher.onExit("target", null, "sig", null, new Object[0], "ignored", null);
            }
        };

        Map<String, List<RuleHandler>> map = new HashMap<>();
        map.put("target", Collections.singletonList(reentrantHandler));
        RuleDispatcher.setRegistry(mapRegistry(map));

        assertFalse(RuleDispatcher.isInAgent());
        RuleDispatcher.onEnter("target", null, "sig", null, new Object[0]);
        assertFalse(RuleDispatcher.isInAgent());

        Object result = RuleDispatcher.onExit("target", null, "sig", null, new Object[0], "ok", null);
        assertEquals("ok", result);
        assertFalse(RuleDispatcher.isInAgent());

        assertEquals(1, enterCalls.get());
        assertEquals(1, exitCalls.get());
    }

    @Test
    void guardResetsAfterCheckedAndUncheckedHandlerExceptions() throws Throwable {
        AtomicInteger invocations = new AtomicInteger(0);

        RuleHandler throwingHandler = new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) throws Throwable {
                int count = invocations.incrementAndGet();
                if (count == 1) {
                    throw new IllegalStateException("unchecked failure");
                }
                if (count == 2) {
                    throw new Exception("checked failure");
                }
            }
        };

        Map<String, List<RuleHandler>> map = new HashMap<>();
        map.put("op", Collections.singletonList(throwingHandler));
        RuleDispatcher.setRegistry(mapRegistry(map));

        assertThrows(IllegalStateException.class, () ->
                RuleDispatcher.onEnter("op", null, "op()", null, new Object[0]));
        assertFalse(RuleDispatcher.isInAgent());

        assertThrows(Exception.class, () ->
                RuleDispatcher.onEnter("op", null, "op()", null, new Object[0]));
        assertFalse(RuleDispatcher.isInAgent());

        RuleDispatcher.onEnter("op", null, "op()", null, new Object[0]);
        assertEquals(3, invocations.get());
        assertFalse(RuleDispatcher.isInAgent());
    }

    @Test
    void multiThreadGuardIndependence() throws Exception {
        CountDownLatch threadAInside = new CountDownLatch(1);
        CountDownLatch releaseThreadA = new CountDownLatch(1);
        AtomicInteger totalExecutions = new AtomicInteger(0);

        RuleHandler blockingHandler = new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) throws Throwable {
                totalExecutions.incrementAndGet();
                String tag = ctx.arg(0);
                if ("A".equals(tag)) {
                    threadAInside.countDown();
                    releaseThreadA.await(5, TimeUnit.SECONDS);
                }
            }
        };

        Map<String, List<RuleHandler>> map = new HashMap<>();
        map.put("concurrent", Collections.singletonList(blockingHandler));
        RuleDispatcher.setRegistry(mapRegistry(map));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Void> futureA = executor.submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    try {
                        RuleDispatcher.onEnter("concurrent", null, "concurrent(String)", null, new Object[]{"A"});
                    } catch (Throwable t) {
                        throw new RuntimeException(t);
                    }
                    return null;
                }
            });

            assertTrue(threadAInside.await(5, TimeUnit.SECONDS));

            Future<Void> futureB = executor.submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    try {
                        RuleDispatcher.onEnter("concurrent", null, "concurrent(String)", null, new Object[]{"B"});
                    } catch (Throwable t) {
                        throw new RuntimeException(t);
                    }
                    return null;
                }
            });

            futureB.get(5, TimeUnit.SECONDS);
            assertEquals(2, totalExecutions.get());

            releaseThreadA.countDown();
            futureA.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void atomicRegistrySwapAndNullReset() throws Throwable {
        List<String> calls = new ArrayList<>();

        Map<String, List<RuleHandler>> v1Map = new HashMap<>();
        v1Map.put("rule", Collections.singletonList(new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                calls.add("v1");
            }
        }));

        RuleDispatcher.setRegistry(mapRegistry(v1Map));
        RuleDispatcher.onEnter("rule", null, "rule()", null, new Object[0]);
        assertEquals(Collections.singletonList("v1"), calls);

        // Swap to v2
        Map<String, List<RuleHandler>> v2Map = new HashMap<>();
        v2Map.put("rule", Collections.singletonList(new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                calls.add("v2");
            }
        }));
        RuleDispatcher.setRegistry(mapRegistry(v2Map));
        RuleDispatcher.onEnter("rule", null, "rule()", null, new Object[0]);
        assertEquals(2, calls.size());
        assertEquals("v2", calls.get(1));

        // Reset to empty via null
        RuleDispatcher.setRegistry(null);
        assertTrue(RuleDispatcher.getRegistry().isEmpty());
        RuleDispatcher.onEnter("rule", null, "rule()", null, new Object[0]);
        assertEquals(2, calls.size());
    }

    @Test
    void onExitPreservesAndOverridesReturnValueIncludingNull() throws Throwable {
        Map<String, List<RuleHandler>> preserveMap = new HashMap<>();
        preserveMap.put("preserve", Collections.singletonList(new RuleHandler() {
            @Override
            public void onExit(InvocationContext ctx) {
                // No override
            }
        }));
        RuleDispatcher.setRegistry(mapRegistry(preserveMap));
        Object preserved = RuleDispatcher.onExit("preserve", null, "sig", null, new Object[0], "original", null);
        assertEquals("original", preserved);

        Map<String, List<RuleHandler>> overrideMap = new HashMap<>();
        overrideMap.put("override", Collections.singletonList(new RuleHandler() {
            @Override
            public void onExit(InvocationContext ctx) {
                ctx.setReturnValue("replaced");
            }
        }));
        overrideMap.put("overrideNull", Collections.singletonList(new RuleHandler() {
            @Override
            public void onExit(InvocationContext ctx) {
                ctx.setReturnValue(null);
            }
        }));
        RuleDispatcher.setRegistry(mapRegistry(overrideMap));

        Object replaced = RuleDispatcher.onExit("override", null, "sig", null, new Object[0], "original", null);
        assertEquals("replaced", replaced);

        Object nulled = RuleDispatcher.onExit("overrideNull", null, "sig", null, new Object[0], "original", null);
        assertNull(nulled);
    }

    @Test
    void auditRuleErrorsFailOpenWhileBlockRulesAndErrorsFailClosed() throws Throwable {
        List<AuditEvent> events = new ArrayList<>();
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
                events.add(event);
            }
        });

        AtomicInteger secondHandlerCalls = new AtomicInteger(0);
        RuleHandler buggyAuditHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b1", "buggy-audit", RuleMetadata.ACTION_AUDIT, "audit");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                throw new NullPointerException("npe inside audit");
            }
        };
        RuleHandler healthyAuditHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b1", "healthy-audit", RuleMetadata.ACTION_AUDIT, "ok");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                secondHandlerCalls.incrementAndGet();
                ctx.enforce("healthy fired");
            }
        };

        List<RuleHandler> handlers = new ArrayList<>();
        handlers.add(buggyAuditHandler);
        handlers.add(healthyAuditHandler);
        Map<String, List<RuleHandler>> map = new HashMap<>();
        map.put("op", handlers);
        RuleDispatcher.setRegistry(mapRegistry(map));

        RuleDispatcher.onEnter("op", String.class, "op()", null, new Object[0]);
        assertEquals(1, secondHandlerCalls.get());
        assertEquals(2, events.size());
        assertEquals("ERROR", events.get(0).getAction());
        assertEquals("b1:buggy-audit", events.get(0).getQualifiedRuleId());
        assertTrue(events.get(0).getMessage().contains("NullPointerException"));
        assertEquals("AUDIT", events.get(1).getAction());
        assertEquals("healthy fired", events.get(1).getMessage());

        // BLOCK rule throwing accidental RuntimeException still fails closed
        RuleHandler buggyBlockHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b1", "buggy-block", RuleMetadata.ACTION_BLOCK, "block");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                throw new IllegalStateException("unexpected block bug");
            }
        };
        RuleDispatcher.setRegistry(mapRegistry(Collections.singletonMap(
                "op", Collections.singletonList(buggyBlockHandler))));
        assertThrows(IllegalStateException.class, () ->
                RuleDispatcher.onEnter("op", String.class, "op()", null, new Object[0]));

        // AUDIT rule throwing RuleBlockedException or Error still propagates
        RuleHandler errorAuditHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b1", "err-audit", RuleMetadata.ACTION_AUDIT, "audit");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                throw new AssertionError("fatal");
            }
        };
        RuleDispatcher.setRegistry(mapRegistry(Collections.singletonMap(
                "op", Collections.singletonList(errorAuditHandler))));
        assertThrows(AssertionError.class, () ->
                RuleDispatcher.onEnter("op", String.class, "op()", null, new Object[0]));
    }

    @Test
    void invokeEnterAndExitBindAndRestoreCurrentRuleEvenOnException() throws Throwable {
        RuleMetadata outer = new RuleMetadata("b", "outer", RuleMetadata.ACTION_AUDIT, "outer");
        RuleMetadata inner = new RuleMetadata("b", "inner", RuleMetadata.ACTION_BLOCK, "inner");
        InvocationContext ctx = new InvocationContext("sig", null, new Object[0]);
        ctx.setCurrentRule(outer);

        RuleHandler okHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return inner;
            }

            @Override
            public void onEnter(InvocationContext c) {
                assertSame(inner, c.rule());
            }

            @Override
            public void onExit(InvocationContext c) {
                assertSame(inner, c.rule());
                throw new IllegalStateException("boom");
            }
        };

        RuleDispatcher.invokeEnter(okHandler, ctx);
        assertSame(outer, ctx.rule());

        assertThrows(IllegalStateException.class, () -> RuleDispatcher.invokeExit(okHandler, ctx));
        assertSame(outer, ctx.rule());
    }

    @Test
    void compositeAuditSinkForwardsInOrderFiltersNullsAndIsolatesRuntimeExceptions() {
        List<String> calls = new ArrayList<>();
        AuditSink first = new AuditSink() {
            @Override
            public void audit(String message) {
                calls.add("first-msg:" + message);
            }

            @Override
            public void audit(AuditEvent event) {
                calls.add("first-evt:" + event.getMessage());
            }
        };
        AuditSink throwing = new AuditSink() {
            @Override
            public void audit(String message) {
                throw new IllegalStateException("sink boom");
            }

            @Override
            public void audit(AuditEvent event) {
                throw new IllegalStateException("event boom");
            }
        };
        AuditSink third = new AuditSink() {
            @Override
            public void audit(String message) {
                calls.add("third-msg:" + message);
            }

            @Override
            public void audit(AuditEvent event) {
                calls.add("third-evt:" + event.getMessage());
            }
        };

        CompositeAuditSink composite = new CompositeAuditSink(null, first, throwing, null, third);
        assertEquals(3, composite.getSinks().size());

        composite.audit("hello");
        AuditEvent evt = new AuditEvent(
                java.time.Instant.now(), "b1", "r1", RuleMetadata.ACTION_AUDIT, "sig()", "alice", "evt-msg");
        composite.audit(evt);

        assertEquals(4, calls.size());
        assertEquals("first-msg:hello", calls.get(0));
        assertEquals("third-msg:hello", calls.get(1));
        assertEquals("first-evt:evt-msg", calls.get(2));
        assertEquals("third-evt:evt-msg", calls.get(3));
    }

    @Test
    void secondaryAuditListenersCoexistWithPrimarySinkAndDoNotBreakBlock() throws Throwable {
        List<AuditEvent> primaryEvents = new ArrayList<>();
        List<AuditEvent> secondaryEvents = new ArrayList<>();

        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
                primaryEvents.add(event);
            }
        });

        AuditSink failingSecondary = new AuditSink() {
            @Override
            public void audit(String message) {
                throw new RuntimeException("secondary failure");
            }

            @Override
            public void audit(AuditEvent event) {
                throw new RuntimeException("secondary event failure");
            }
        };
        AuditSink healthySecondary = new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
                secondaryEvents.add(event);
            }
        };

        RuleDispatcher.addAuditSink(null);
        RuleDispatcher.addAuditSink(failingSecondary);
        RuleDispatcher.addAuditSink(healthySecondary);
        RuleDispatcher.addAuditSink(healthySecondary);
        assertEquals(2, RuleDispatcher.getAuditListeners().size());

        RuleHandler blockHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("sec", "block-rule", RuleMetadata.ACTION_BLOCK, "blocked");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                ctx.enforce("blocked by policy");
            }
        };
        RuleDispatcher.setRegistry(mapRegistry(Collections.singletonMap(
                "op", Collections.singletonList(blockHandler))));

        assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.onEnter("op", String.class, "op()", null, new Object[0]));

        assertEquals(1, primaryEvents.size());
        assertEquals(1, secondaryEvents.size());
        assertEquals("BLOCK", primaryEvents.get(0).getAction());
        assertEquals("sec:block-rule", secondaryEvents.get(0).getQualifiedRuleId());

        assertTrue(RuleDispatcher.removeAuditSink(healthySecondary));
        assertFalse(RuleDispatcher.removeAuditSink(healthySecondary));
        assertFalse(RuleDispatcher.removeAuditSink(null));
        assertEquals(1, RuleDispatcher.getAuditListeners().size());
    }

    @Test
    void runAsAgentSupportsNestingAndRestoresGuardOnException() {
        assertFalse(RuleDispatcher.isInAgent());
        RuleDispatcher.runAsAgent(new Runnable() {
            @Override
            public void run() {
                assertTrue(RuleDispatcher.isInAgent());
                RuleDispatcher.runAsAgent(new Runnable() {
                    @Override
                    public void run() {
                        assertTrue(RuleDispatcher.isInAgent());
                    }
                });
                assertTrue(RuleDispatcher.isInAgent());
            }
        });
        assertFalse(RuleDispatcher.isInAgent());

        assertThrows(IllegalStateException.class, () ->
                RuleDispatcher.runAsAgent(new Runnable() {
                    @Override
                    public void run() {
                        assertTrue(RuleDispatcher.isInAgent());
                        throw new IllegalStateException("inside runAsAgent");
                    }
                }));
        assertFalse(RuleDispatcher.isInAgent());
    }

    @Test
    void throwingPrimaryAuditSinkStillNotifiesSecondaryListenersPreservesBlockAndIsolatesAuditErrors() throws Throwable {
        List<AuditEvent> secondaryEvents = new ArrayList<>();
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                throw new RuntimeException("primary string failure");
            }

            @Override
            public void audit(AuditEvent event) {
                throw new RuntimeException("primary event failure");
            }
        });
        RuleDispatcher.addAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
                secondaryEvents.add(event);
            }
        });

        RuleHandler blockHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("sec", "block-rule", RuleMetadata.ACTION_BLOCK, "blocked");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                ctx.enforce("blocked despite sink failure");
            }
        };
        RuleDispatcher.setRegistry(mapRegistry(Collections.singletonMap(
                "blockOp", Collections.singletonList(blockHandler))));

        RuleBlockedException ex = assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.onEnter("blockOp", String.class, "blockOp()", null, new Object[0]));
        assertEquals("blocked despite sink failure", ex.getMessage());
        assertEquals(1, secondaryEvents.size());
        assertEquals("BLOCK", secondaryEvents.get(0).getAction());

        // Also verify throwing primary sink does not escape during AUDIT handler error reporting
        RuleHandler buggyAuditHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("sec", "audit-bug", RuleMetadata.ACTION_AUDIT, "audit");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                throw new IllegalArgumentException("audit handler bug");
            }
        };
        RuleDispatcher.setRegistry(mapRegistry(Collections.singletonMap(
                "auditOp", Collections.singletonList(buggyAuditHandler))));

        RuleDispatcher.onEnter("auditOp", String.class, "auditOp()", null, new Object[0]);
        assertEquals(2, secondaryEvents.size());
        assertEquals("ERROR", secondaryEvents.get(1).getAction());
    }

    @Test
    void contextFreeRegistrySkipsInvocationContextWhenEmptyWhileLegacyRegistryStillReceivesContext() throws Throwable {
        AtomicInteger contextFreeCalls = new AtomicInteger(0);
        AtomicInteger legacyCalls = new AtomicInteger(0);
        RuleRegistry contextFreeEmpty = new RuleRegistry() {
            @Override
            public List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx) {
                legacyCalls.incrementAndGet();
                return Collections.emptyList();
            }

            @Override
            public boolean supportsContextFreeResolution() {
                return true;
            }

            @Override
            public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, Object self) {
                contextFreeCalls.incrementAndGet();
                return Collections.emptyList();
            }
        };

        RuleDispatcher.setRegistry(contextFreeEmpty);
        Object unchanged = RuleDispatcher.onExit("missing", String.class, "missing()", null, new Object[0], "val", null);
        assertEquals("val", unchanged);
        assertEquals(1, contextFreeCalls.get());
        assertEquals(0, legacyCalls.get());

        // Legacy 2-arg RuleRegistry lambda continues to receive InvocationContext
        RuleDispatcher.setRegistry((targetKey, ctx) -> {
            assertEquals("legacy()", ctx.signature());
            assertSame(String.class, ctx.targetClass());
            legacyCalls.incrementAndGet();
            return Collections.emptyList();
        });
        assertEquals("val2", RuleDispatcher.onExit("legacy", String.class, "legacy()", null, new Object[0], "val2", null));
        assertEquals(1, legacyCalls.get());
    }
}
