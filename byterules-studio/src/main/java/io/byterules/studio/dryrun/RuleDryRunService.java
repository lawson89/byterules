package io.byterules.studio.dryrun;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleBlockedException;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleHandler;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Headless-testable service for compiling and executing a single ByteRules rule in-process against synthetic inputs.
 */
public final class RuleDryRunService {

    private static final int MAX_DRY_RUN_THREADS = 4;
    private static final int MAX_DRY_RUN_QUEUE_CAPACITY = 16;
    private static final Object DRY_RUN_LOCK = new Object();
    private static final ExecutorService DRY_RUN_EXECUTOR = createDryRunExecutor();

    private static ExecutorService createDryRunExecutor() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                MAX_DRY_RUN_THREADS,
                MAX_DRY_RUN_THREADS,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<Runnable>(MAX_DRY_RUN_QUEUE_CAPACITY),
                new ThreadFactory() {
                    private int count = 1;

                    @Override
                    public synchronized Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "byterules-studio-dryrun-" + count++);
                        t.setDaemon(true);
                        return t;
                    }
                });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    private final RuleSetCompiler ruleSetCompiler;

    /** Creates a dry-run service with a default {@link RuleSetCompiler}. */
    public RuleDryRunService() {
        this(new RuleSetCompiler());
    }

    /**
     * Creates a dry-run service using the supplied {@link RuleSetCompiler}.
     *
     * @param ruleSetCompiler rule set compiler
     */
    public RuleDryRunService(RuleSetCompiler ruleSetCompiler) {
        this.ruleSetCompiler = Objects.requireNonNull(ruleSetCompiler, "ruleSetCompiler must not be null");
    }

    /**
     * Compiles and executes the requested rule on a bounded daemon thread with timeout enforcement,
     * capturing emitted audit events and restoring {@link io.byterules.bootstrap.RuleContext} state
     * afterward.
     *
     * @param request dry-run request specification
     * @return the structured {@link DryRunResult}
     */
    public DryRunResult execute(final DryRunRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("DryRunRequest must not be null");
        }
        long startNanos = System.nanoTime();
        if (request.getBundlePath() == null) {
            return errorResult(DryRunOutcome.COMPILE_ERROR, startNanos, null,
                    new IllegalArgumentException("Bundle path is required."));
        }
        if (request.getQualifiedRuleId() == null || request.getQualifiedRuleId().trim().isEmpty()) {
            return errorResult(DryRunOutcome.COMPILE_ERROR, startNanos, null,
                    new IllegalArgumentException("Qualified rule ID is required."));
        }

        final CompiledRule compiledRule;
        try {
            compiledRule = compileTargetRule(request);
        } catch (Exception ex) {
            return errorResult(DryRunOutcome.COMPILE_ERROR, startNanos, null, ex);
        }

        final ParsedDryRunInputs inputs;
        try {
            inputs = parseDryRunInputs(request);
        } catch (Exception ex) {
            return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, null, ex);
        }

        return executeInIsolatedSandbox(request, compiledRule.getHandler(), inputs, startNanos);
    }

    private CompiledRule compileTargetRule(DryRunRequest request) {
        CompiledRuleSet ruleSet = ruleSetCompiler.compile(
                request.getBundlePath(), null, request.isTestModeEnabled());
        Optional<CompiledRule> found = ruleSet.findById(request.getQualifiedRuleId().trim());
        if (!found.isPresent()) {
            throw new IllegalArgumentException("Rule not found (or disabled in current mode): "
                    + request.getQualifiedRuleId());
        }
        return found.get();
    }

    private static ParsedDryRunInputs parseDryRunInputs(DryRunRequest request) {
        List<TypedValueSpec> argSpecs = request.getArguments();
        Object[] parsedArgs = new Object[argSpecs.size()];
        for (int i = 0; i < argSpecs.size(); i++) {
            parsedArgs[i] = argSpecs.get(i).parse();
        }
        Object parsedReturnValue = request.getReturnValue().parse();
        Map<String, Object> parsedAttributes = new LinkedHashMap<>();
        for (Map.Entry<String, TypedValueSpec> entry : request.getContextAttributes().entrySet()) {
            if (entry.getKey() != null && !entry.getKey().trim().isEmpty()) {
                parsedAttributes.put(entry.getKey().trim(), entry.getValue().parse());
            }
        }
        return new ParsedDryRunInputs(parsedArgs, parsedReturnValue, parsedAttributes);
    }

    private static AuditSink createCapturingDispatcherSink(
            final AtomicBoolean cancelled,
            final List<AuditEvent> capturedEvents) {
        return new AuditSink() {
            @Override
            public void audit(String message) {
                // Direct InvocationContext sink already captures ctx.audit calls.
            }

            @Override
            public void audit(AuditEvent event) {
                if (cancelled.get() || event == null) {
                    return;
                }
                synchronized (capturedEvents) {
                    if (!cancelled.get() && !capturedEvents.contains(event)) {
                        capturedEvents.add(event);
                    }
                }
            }
        };
    }

    private static DryRunResult executeInIsolatedSandbox(
            final DryRunRequest request,
            final RuleHandler handler,
            final ParsedDryRunInputs inputs,
            final long startNanos) {
        synchronized (DRY_RUN_LOCK) {
            Map<String, Object> savedGlobal = RuleContext.global().snapshot();
            RuleContext.global().clear();

            final AtomicBoolean cancelled = new AtomicBoolean(false);
            final List<AuditEvent> capturedEvents = Collections.synchronizedList(new ArrayList<AuditEvent>());
            final AuditSink dispatcherSink = createCapturingDispatcherSink(cancelled, capturedEvents);

            RuleDispatcher.addAuditSink(dispatcherSink);
            Future<DryRunResult> future = null;
            try {
                future = DRY_RUN_EXECUTOR.submit(new Callable<DryRunResult>() {
                    @Override
                    public DryRunResult call() {
                        return runIsolated(
                                request,
                                handler,
                                inputs.args,
                                inputs.returnValue,
                                inputs.attributes,
                                startNanos,
                                cancelled,
                                capturedEvents,
                                dispatcherSink);
                    }
                });
                return future.get(request.getTimeoutMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                cancelled.set(true);
                if (future != null) {
                    future.cancel(true);
                }
                RuleDispatcher.removeAuditSink(dispatcherSink);
                long elapsedMillis = elapsedMillis(startNanos);
                return new DryRunResult(
                        DryRunOutcome.TIMED_OUT,
                        elapsedMillis,
                        null,
                        null,
                        inputs.returnValue,
                        inputs.returnValue,
                        false,
                        TimeoutException.class.getName(),
                        "Dry-run timed out after " + request.getTimeoutMillis() + " ms",
                        null,
                        Collections.<AuditEvent>emptyList(),
                        Collections.<String, Object>emptyMap());
            } catch (InterruptedException ex) {
                cancelled.set(true);
                if (future != null) {
                    future.cancel(true);
                }
                Thread.currentThread().interrupt();
                return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, inputs.returnValue, ex);
            } catch (RejectedExecutionException ex) {
                cancelled.set(true);
                return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, inputs.returnValue, ex);
            } catch (ExecutionException ex) {
                Throwable cause = ex.getCause();
                if (cause == null) {
                    cause = ex;
                }
                return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, inputs.returnValue, cause);
            } finally {
                cancelled.set(true);
                RuleDispatcher.removeAuditSink(dispatcherSink);
                restoreGlobalContext(savedGlobal);
            }
        }
    }

    private static final class ParsedDryRunInputs {
        private final Object[] args;
        private final Object returnValue;
        private final Map<String, Object> attributes;

        private ParsedDryRunInputs(Object[] args, Object returnValue, Map<String, Object> attributes) {
            this.args = args;
            this.returnValue = returnValue;
            this.attributes = attributes;
        }
    }

    private static void restoreGlobalContext(Map<String, Object> savedGlobal) {
        RuleContext.GlobalContext global = RuleContext.global();
        global.clear();
        for (Map.Entry<String, Object> entry : savedGlobal.entrySet()) {
            global.put(entry.getKey(), entry.getValue());
        }
    }

    private static DryRunResult runIsolated(
            DryRunRequest request,
            RuleHandler handler,
            Object[] parsedArgs,
            Object initialReturnValue,
            Map<String, Object> parsedAttributes,
            long startNanos,
            final AtomicBoolean cancelled,
            final List<AuditEvent> capturedEvents,
            AuditSink dispatcherSink) {
        if (cancelled.get()) {
            return new DryRunResult(
                    DryRunOutcome.TIMED_OUT,
                    elapsedMillis(startNanos),
                    null,
                    null,
                    initialReturnValue,
                    initialReturnValue,
                    false,
                    TimeoutException.class.getName(),
                    "Dry-run cancelled before execution",
                    null,
                    Collections.<AuditEvent>emptyList(),
                    Collections.<String, Object>emptyMap());
        }
        AuditSink directSink = new AuditSink() {
            @Override
            public void audit(String message) {
                if (cancelled.get()) {
                    return;
                }
                capturedEvents.add(new AuditEvent(
                        Instant.now(),
                        "",
                        "",
                        "AUDIT",
                        request.getSignature(),
                        request.getUser(),
                        message));
            }

            @Override
            public void audit(AuditEvent event) {
                if (cancelled.get() || event == null) {
                    return;
                }
                capturedEvents.add(event);
            }
        };

        try (RuleContext rc = RuleContext.open()) {
            if (request.getUser() != null && !request.getUser().trim().isEmpty()) {
                rc.setUser(request.getUser().trim());
            }
            for (Map.Entry<String, Object> entry : parsedAttributes.entrySet()) {
                rc.put(entry.getKey(), entry.getValue());
            }

            InvocationContext ctx = new InvocationContext(
                    request.getSignature(),
                    null,
                    parsedArgs,
                    initialReturnValue,
                    null,
                    directSink);

            try {
                DryRunPhase phase = request.getPhase();
                if (phase == DryRunPhase.ENTRY || phase == DryRunPhase.BOTH) {
                    RuleDispatcher.invokeEnter(handler, ctx);
                }
                if (phase == DryRunPhase.EXIT || phase == DryRunPhase.BOTH) {
                    RuleDispatcher.invokeExit(handler, ctx);
                }

                Object finalReturn = ctx.returnValue();
                boolean overridden = ctx.isReturnValueOverridden();
                DryRunOutcome outcome;
                if (overridden) {
                    outcome = DryRunOutcome.RETURN_OVERRIDDEN;
                } else {
                    outcome = DryRunOutcome.ALLOWED;
                }
                return new DryRunResult(
                        outcome,
                        elapsedMillis(startNanos),
                        null,
                        null,
                        initialReturnValue,
                        finalReturn,
                        overridden,
                        null,
                        null,
                        null,
                        capturedEvents,
                        rc.snapshot());
            } catch (RuleBlockedException blocked) {
                return new DryRunResult(
                        DryRunOutcome.BLOCKED,
                        elapsedMillis(startNanos),
                        blocked.getQualifiedRuleId(),
                        blocked.getMessage(),
                        initialReturnValue,
                        ctx.returnValue(),
                        ctx.isReturnValueOverridden(),
                        RuleBlockedException.class.getName(),
                        blocked.getMessage(),
                        null,
                        capturedEvents,
                        rc.snapshot());
            } catch (Throwable ex) {
                return new DryRunResult(
                        DryRunOutcome.HANDLER_ERROR,
                        elapsedMillis(startNanos),
                        null,
                        null,
                        initialReturnValue,
                        ctx.returnValue(),
                        ctx.isReturnValueOverridden(),
                        ex.getClass().getName(),
                        ex.getMessage(),
                        formatStackTrace(ex),
                        capturedEvents,
                        rc.snapshot());
            }
        } finally {
            RuleDispatcher.removeAuditSink(dispatcherSink);
        }
    }

    private static DryRunResult errorResult(
            DryRunOutcome outcome,
            long startNanos,
            Object initialReturnValue,
            Throwable ex) {
        return new DryRunResult(
                outcome,
                elapsedMillis(startNanos),
                null,
                null,
                initialReturnValue,
                initialReturnValue,
                false,
                ex.getClass().getName(),
                ex.getMessage(),
                formatStackTrace(ex),
                Collections.<AuditEvent>emptyList(),
                Collections.<String, Object>emptyMap());
    }

    private static long elapsedMillis(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static String formatStackTrace(Throwable ex) {
        StringWriter sw = new StringWriter();
        ex.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }
}
