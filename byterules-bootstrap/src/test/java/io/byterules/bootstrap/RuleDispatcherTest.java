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
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        ByteRulesStatus.reset();
    }

    private static RuleRegistry mapRegistry(Map<String, List<RuleHandler>> map) {
        return (targetKey, targetClass) -> map.getOrDefault(targetKey, Collections.emptyList());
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
                assertNotNull(ctx.rule());
                assertEquals("b1:healthy-audit", ctx.rule().getQualifiedId());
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
        assertEquals("op()", events.get(0).getSignature());
        assertEquals("Handler error (java.lang.NullPointerException): npe inside audit", events.get(0).getMessage());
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
    void registryResolvesWithTargetClassAndShortCircuitsWhenEmpty() throws Throwable {
        AtomicInteger calls = new AtomicInteger(0);
        Object targetSelf = new Object();

        RuleDispatcher.setRegistry((targetKey, targetClass) -> {
            assertEquals("missing", targetKey);
            assertSame(String.class, targetClass);
            calls.incrementAndGet();
            return Collections.emptyList();
        });
        assertEquals("val", RuleDispatcher.onExit("missing", String.class, "missing()", targetSelf, new Object[0], "val", null));
        assertEquals(1, calls.get());

        RuleDispatcher.setRegistry((targetKey, targetClass) -> {
            calls.incrementAndGet();
            return null;
        });
        assertEquals("val2", RuleDispatcher.onExit("missing", String.class, "missing()", targetSelf, new Object[0], "val2", null));
        assertEquals(2, calls.get());
    }

    @Test
    void dispatchingAuditSinkHandlesNullEventStringFanOutAndSharedDefaultSink() {
        List<String> primaryMessages = new ArrayList<>();
        List<String> listenerMessages = new ArrayList<>();
        List<AuditEvent> primaryEvents = new ArrayList<>();
        List<AuditEvent> listenerEvents = new ArrayList<>();

        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                primaryMessages.add(message);
            }

            @Override
            public void audit(AuditEvent event) {
                primaryEvents.add(event);
            }
        });
        assertFalse(RuleDispatcher.isDefaultAuditSink());
        RuleDispatcher.addAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                listenerMessages.add(message);
            }

            @Override
            public void audit(AuditEvent event) {
                listenerEvents.add(event);
            }
        });

        DispatchingAuditSink.INSTANCE.audit("plain-msg");
        DispatchingAuditSink.INSTANCE.audit((AuditEvent) null);

        assertEquals(Collections.singletonList("plain-msg"), primaryMessages);
        assertEquals(Collections.singletonList("plain-msg"), listenerMessages);
        assertTrue(primaryEvents.isEmpty());
        assertTrue(listenerEvents.isEmpty());

        RuleDispatcher.setAuditSink(null);
        assertTrue(RuleDispatcher.isDefaultAuditSink());
        AuditSink firstDefault = RuleDispatcher.getAuditSink();
        AuditSink secondaryOnlyListener = message -> {};
        RuleDispatcher.addAuditSink(secondaryOnlyListener);
        assertTrue(RuleDispatcher.isDefaultAuditSink());
        RuleDispatcher.removeAuditSink(secondaryOnlyListener);
        assertTrue(RuleDispatcher.isDefaultAuditSink());
        RuleDispatcher.setAuditSink(null);
        AuditSink secondDefault = RuleDispatcher.getAuditSink();
        assertNotNull(firstDefault);
        assertSame(firstDefault, secondDefault);
    }

    @Test
    void dispatchUsesPhaseAwareResolveHandlersAndShortCircuitsEmptyPhase() throws Throwable {
        List<Boolean> requestedExits = new ArrayList<>();
        AtomicInteger enterCalls = new AtomicInteger(0);
        AtomicInteger exitCalls = new AtomicInteger(0);
        RuleHandler exitOnly = new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                enterCalls.incrementAndGet();
            }

            @Override
            public void onExit(InvocationContext ctx) {
                exitCalls.incrementAndGet();
            }
        };

        RuleDispatcher.setRegistry(new RuleRegistry() {
            @Override
            public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass) {
                throw new AssertionError("2-arg resolveHandlers should not be called by RuleDispatcher");
            }

            @Override
            public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, boolean exit) {
                requestedExits.add(exit);
                if (exit) {
                    return Collections.singletonList(exitOnly);
                }
                return Collections.emptyList();
            }
        });

        RuleDispatcher.onEnter("mixed", String.class, "mixed()", null, new Object[0]);
        RuleDispatcher.onExit("mixed", String.class, "mixed()", null, new Object[0], "ok", null);

        assertEquals(2, requestedExits.size());
        assertFalse(requestedExits.get(0));
        assertTrue(requestedExits.get(1));
        assertEquals(0, enterCalls.get());
        assertEquals(1, exitCalls.get());
        assertEquals(1L, ByteRulesStatus.current().getEvaluatedCount());
    }

    @Test
    void runtimeMetricsTrackEvaluatedAuditBlockedInjectedAndRuleErrorsWithoutDoubleCounting() throws Throwable {
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
            }

            @Override
            public void audit(AuditEvent event) {
            }
        });

        RuleHandler auditHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b", "r-audit", RuleMetadata.ACTION_AUDIT, "audit");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                ctx.enforce("audit event");
            }
        };
        RuleHandler blockEnforceHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b", "r-block-enforce", RuleMetadata.ACTION_BLOCK, "blocked");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                ctx.enforce("blocked by enforce");
            }
        };
        RuleHandler blockDirectThrowHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b", "r-block-direct", RuleMetadata.ACTION_BLOCK, "blocked");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                throw new RuleBlockedException("b", "r-block-direct", "blocked directly");
            }
        };
        RuleHandler injectHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b", "r-inject", RuleMetadata.ACTION_INJECT, "inject");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                ctx.enforce("injected fault");
            }
        };
        RuleHandler buggyAuditHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("b", "r-error", RuleMetadata.ACTION_AUDIT, "err");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                throw new IllegalStateException("audit boom");
            }
        };

        Map<String, List<RuleHandler>> map = new HashMap<>();
        map.put("audit", Collections.singletonList(auditHandler));
        map.put("blockEnforce", Collections.singletonList(blockEnforceHandler));
        map.put("blockDirect", Collections.singletonList(blockDirectThrowHandler));
        map.put("inject", Collections.singletonList(injectHandler));
        map.put("error", Collections.singletonList(buggyAuditHandler));
        RuleDispatcher.setRegistry(mapRegistry(map));

        RuleDispatcher.onEnter("audit", String.class, "audit()", null, new Object[0]);
        assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.onEnter("blockEnforce", String.class, "blockEnforce()", null, new Object[0]));
        assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.onEnter("blockDirect", String.class, "blockDirect()", null, new Object[0]));
        RuleDispatcher.onEnter("inject", String.class, "inject()", null, new Object[0]);
        RuleDispatcher.onEnter("error", String.class, "error()", null, new Object[0]);

        AgentStatus status = ByteRulesStatus.current();
        assertEquals(5L, status.getEvaluatedCount());
        assertEquals(1L, status.getAuditCount());
        assertEquals(2L, status.getBlockedCount());
        assertEquals(1L, status.getInjectedCount());
        assertEquals(1L, status.getRuleErrorCount());
    }

    @Test
    void reentrancyGuardHandlesNestedRunAsAgentDispatchAndErrorRecoveryOnSameThread() throws Throwable {
        AtomicInteger innerDispatchCalls = new AtomicInteger(0);
        AtomicInteger normalDispatchCalls = new AtomicInteger(0);
        RuleHandler nestedHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("sec", "nested-guard", RuleMetadata.ACTION_AUDIT, "nested");
            }

            @Override
            public void onEnter(InvocationContext ctx) throws Throwable {
                assertTrue(RuleDispatcher.isInAgent());
                normalDispatchCalls.incrementAndGet();
                RuleDispatcher.runAsAgent(new Runnable() {
                    @Override
                    public void run() {
                        assertTrue(RuleDispatcher.isInAgent());
                        try {
                            RuleDispatcher.onEnter("innerOp", String.class, "innerOp()", null, new Object[0]);
                        } catch (Throwable t) {
                            throw new RuntimeException(t);
                        }
                    }
                });
                assertTrue(RuleDispatcher.isInAgent());
                String mode = (String) ctx.argOrNull(0);
                if ("error".equals(mode)) {
                    throw new AssertionError("boom error");
                }
                if ("block".equals(mode)) {
                    ctx.enforce("blocked");
                }
                if ("runtime".equals(mode)) {
                    throw new IllegalStateException("boom runtime");
                }
            }
        };
        RuleHandler innerHandler = new RuleHandler() {
            @Override
            public void onEnter(InvocationContext ctx) {
                innerDispatchCalls.incrementAndGet();
            }
        };
        Map<String, List<RuleHandler>> map = new HashMap<>();
        map.put("outerOp", Collections.singletonList(nestedHandler));
        map.put("innerOp", Collections.singletonList(innerHandler));
        RuleDispatcher.setRegistry(mapRegistry(map));

        // AssertionError propagates and resets guard[0] to false
        assertThrows(AssertionError.class, () ->
                RuleDispatcher.onEnter("outerOp", String.class, "outerOp(String)", null, new Object[]{"error"}));
        assertFalse(RuleDispatcher.isInAgent());
        assertEquals(0, innerDispatchCalls.get());

        // RuleBlockedException propagates and resets guard[0] to false
        RuleHandler blockHandler = new RuleHandler() {
            @Override
            public RuleMetadata metadata() {
                return new RuleMetadata("sec", "nested-block", RuleMetadata.ACTION_BLOCK, "blocked");
            }

            @Override
            public void onEnter(InvocationContext ctx) {
                assertTrue(RuleDispatcher.isInAgent());
                normalDispatchCalls.incrementAndGet();
                ctx.enforce("blocked");
            }
        };
        map.put("blockOp", Collections.singletonList(blockHandler));
        RuleDispatcher.setRegistry(mapRegistry(map));
        assertThrows(RuleBlockedException.class, () ->
                RuleDispatcher.onEnter("blockOp", String.class, "blockOp()", null, new Object[0]));
        assertFalse(RuleDispatcher.isInAgent());
        assertEquals(0, innerDispatchCalls.get());

        // AUDIT RuntimeException is isolated and resets guard[0] to false
        RuleDispatcher.onEnter("outerOp", String.class, "outerOp(String)", null, new Object[]{"runtime"});
        assertFalse(RuleDispatcher.isInAgent());
        assertEquals(0, innerDispatchCalls.get());

        // AssertionError inside runAsAgent also resets guard[0] to false
        assertThrows(AssertionError.class, () ->
                RuleDispatcher.runAsAgent(new Runnable() {
                    @Override
                    public void run() {
                        assertTrue(RuleDispatcher.isInAgent());
                        throw new AssertionError("inside runAsAgent");
                    }
                }));
        assertFalse(RuleDispatcher.isInAgent());

        // Subsequent normal dispatch on the same thread executes cleanly
        RuleDispatcher.onEnter("outerOp", String.class, "outerOp(String)", null, new Object[]{"ok"});
        assertFalse(RuleDispatcher.isInAgent());
        assertEquals(4, normalDispatchCalls.get());
        assertEquals(0, innerDispatchCalls.get());
    }
}
