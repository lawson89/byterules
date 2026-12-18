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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleDispatcherTest {

    @BeforeEach
    @AfterEach
    void resetDispatcher() {
        RuleDispatcher.setRegistry(null);
        RuleDispatcher.setAuditSink(null);
        RuleContext.current().clear();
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
                RuleDispatcher.onEnter("target", "sig", null, new Object[0]);
                RuleDispatcher.onExit("target", "sig", null, new Object[0], "ignored", null);
            }

            @Override
            public void onExit(InvocationContext ctx) throws Throwable {
                assertTrue(RuleDispatcher.isInAgent());
                exitCalls.incrementAndGet();
                RuleDispatcher.onEnter("target", "sig", null, new Object[0]);
                RuleDispatcher.onExit("target", "sig", null, new Object[0], "ignored", null);
            }
        };

        Map<String, List<RuleHandler>> map = new HashMap<String, List<RuleHandler>>();
        map.put("target", Collections.singletonList(reentrantHandler));
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(map));

        assertFalse(RuleDispatcher.isInAgent());
        RuleDispatcher.onEnter("target", "sig", null, new Object[0]);
        assertFalse(RuleDispatcher.isInAgent());

        Object result = RuleDispatcher.onExit("target", "sig", null, new Object[0], "ok", null);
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

        Map<String, List<RuleHandler>> map = new HashMap<String, List<RuleHandler>>();
        map.put("op", Collections.singletonList(throwingHandler));
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(map));

        assertThrows(IllegalStateException.class, () ->
                RuleDispatcher.onEnter("op", "op()", null, new Object[0]));
        assertFalse(RuleDispatcher.isInAgent());

        assertThrows(Exception.class, () ->
                RuleDispatcher.onEnter("op", "op()", null, new Object[0]));
        assertFalse(RuleDispatcher.isInAgent());

        RuleDispatcher.onEnter("op", "op()", null, new Object[0]);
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

        Map<String, List<RuleHandler>> map = new HashMap<String, List<RuleHandler>>();
        map.put("concurrent", Collections.singletonList(blockingHandler));
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(map));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Void> futureA = executor.submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    try {
                        RuleDispatcher.onEnter("concurrent", "concurrent(String)", null, new Object[]{"A"});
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
                        RuleDispatcher.onEnter("concurrent", "concurrent(String)", null, new Object[]{"B"});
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
    void atomicRegistrySwapAndDefensiveCopyImmutability() throws Throwable {
        List<String> calls = new ArrayList<String>();

        List<RuleHandler> mutableList = new ArrayList<RuleHandler>();
        mutableList.add(new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                calls.add("v1");
            }
        });
        Map<String, List<RuleHandler>> sourceMap = new HashMap<String, List<RuleHandler>>();
        sourceMap.put("rule", mutableList);

        RuleRegistry v1 = RuleRegistry.ofMap(sourceMap);

        // Mutating original collections after ofMap() must not affect the snapshot
        mutableList.add(new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                calls.add("mutated");
            }
        });
        sourceMap.clear();

        RuleDispatcher.setRegistry(v1);
        RuleDispatcher.onEnter("rule", "rule()", null, new Object[0]);
        assertEquals(Collections.singletonList("v1"), calls);

        // Swap to v2
        Map<String, List<RuleHandler>> v2Map = new HashMap<String, List<RuleHandler>>();
        v2Map.put("rule", Collections.singletonList(new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                calls.add("v2");
            }
        }));
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(v2Map));
        RuleDispatcher.onEnter("rule", "rule()", null, new Object[0]);
        assertEquals(2, calls.size());
        assertEquals("v2", calls.get(1));

        // Reset to empty via null
        RuleDispatcher.setRegistry(null);
        assertTrue(RuleDispatcher.getRegistry().isEmpty());
        RuleDispatcher.onEnter("rule", "rule()", null, new Object[0]);
        assertEquals(2, calls.size());
    }

    @Test
    void onExitPreservesAndOverridesReturnValueIncludingNull() throws Throwable {
        Map<String, List<RuleHandler>> preserveMap = new HashMap<String, List<RuleHandler>>();
        preserveMap.put("preserve", Collections.singletonList(new RuleHandler() {
            @Override
            public void onExit(InvocationContext ctx) {
                // No override
            }
        }));
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(preserveMap));
        Object preserved = RuleDispatcher.onExit("preserve", "sig", null, new Object[0], "original", null);
        assertEquals("original", preserved);

        Map<String, List<RuleHandler>> overrideMap = new HashMap<String, List<RuleHandler>>();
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
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(overrideMap));

        Object replaced = RuleDispatcher.onExit("override", "sig", null, new Object[0], "original", null);
        assertEquals("replaced", replaced);

        Object nulled = RuleDispatcher.onExit("overrideNull", "sig", null, new Object[0], "original", null);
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
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(map));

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
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(Collections.singletonMap(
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
        RuleDispatcher.setRegistry(RuleRegistry.ofMap(Collections.singletonMap(
                "op", Collections.singletonList(errorAuditHandler))));
        assertThrows(AssertionError.class, () ->
                RuleDispatcher.onEnter("op", String.class, "op()", null, new Object[0]));
    }
}
