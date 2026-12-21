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
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Headless-testable service for compiling and executing a single ByteRules rule in-process against synthetic inputs.
 */
public final class RuleDryRunService {

    private static final Object DRY_RUN_LOCK = new Object();
    private static final ExecutorService DRY_RUN_EXECUTOR = Executors.newCachedThreadPool(new ThreadFactory() {
        private int count = 1;

        @Override
        public synchronized Thread newThread(Runnable r) {
            Thread t = new Thread(r, "byterules-studio-dryrun-" + count++);
            t.setDaemon(true);
            return t;
        }
    });

    private final RuleSetCompiler ruleSetCompiler;

    public RuleDryRunService() {
        this(new RuleSetCompiler());
    }

    public RuleDryRunService(RuleSetCompiler ruleSetCompiler) {
        this.ruleSetCompiler = Objects.requireNonNull(ruleSetCompiler, "ruleSetCompiler must not be null");
    }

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
            CompiledRuleSet ruleSet = ruleSetCompiler.compile(
                    request.getBundlePath(), null, request.isTestModeEnabled());
            Optional<CompiledRule> found = ruleSet.findById(request.getQualifiedRuleId().trim());
            if (!found.isPresent()) {
                return errorResult(DryRunOutcome.COMPILE_ERROR, startNanos, null,
                        new IllegalArgumentException("Rule not found (or disabled in current mode): "
                                + request.getQualifiedRuleId()));
            }
            compiledRule = found.get();
        } catch (Exception ex) {
            return errorResult(DryRunOutcome.COMPILE_ERROR, startNanos, null, ex);
        }

        final Object[] parsedArgs;
        final Object parsedReturnValue;
        final Map<String, Object> parsedAttributes;
        try {
            List<TypedValueSpec> argSpecs = request.getArguments();
            parsedArgs = new Object[argSpecs.size()];
            for (int i = 0; i < argSpecs.size(); i++) {
                parsedArgs[i] = argSpecs.get(i).parse();
            }
            parsedReturnValue = request.getReturnValue().parse();
            parsedAttributes = new LinkedHashMap<>();
            for (Map.Entry<String, TypedValueSpec> entry : request.getContextAttributes().entrySet()) {
                if (entry.getKey() != null && !entry.getKey().trim().isEmpty()) {
                    parsedAttributes.put(entry.getKey().trim(), entry.getValue().parse());
                }
            }
        } catch (Exception ex) {
            return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, null, ex);
        }

        synchronized (DRY_RUN_LOCK) {
            Future<DryRunResult> future = DRY_RUN_EXECUTOR.submit(new Callable<DryRunResult>() {
                @Override
                public DryRunResult call() {
                    return runIsolated(request, compiledRule.getHandler(), parsedArgs, parsedReturnValue,
                            parsedAttributes, startNanos);
                }
            });
            try {
                return future.get(request.getTimeoutMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                future.cancel(true);
                long elapsedMillis = elapsedMillis(startNanos);
                return new DryRunResult(
                        DryRunOutcome.TIMED_OUT,
                        elapsedMillis,
                        null,
                        null,
                        parsedReturnValue,
                        parsedReturnValue,
                        false,
                        TimeoutException.class.getName(),
                        "Dry-run timed out after " + request.getTimeoutMillis() + " ms",
                        null,
                        Collections.<AuditEvent>emptyList(),
                        Collections.<String, Object>emptyMap());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, parsedReturnValue, ex);
            } catch (ExecutionException ex) {
                Throwable cause = ex.getCause();
                if (cause == null) {
                    cause = ex;
                }
                return errorResult(DryRunOutcome.HANDLER_ERROR, startNanos, parsedReturnValue, cause);
            }
        }
    }

    private static DryRunResult runIsolated(
            DryRunRequest request,
            RuleHandler handler,
            Object[] parsedArgs,
            Object initialReturnValue,
            Map<String, Object> parsedAttributes,
            long startNanos) {
        final List<AuditEvent> capturedEvents = Collections.synchronizedList(new ArrayList<AuditEvent>());
        AuditSink directSink = new AuditSink() {
            @Override
            public void audit(String message) {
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
                if (event != null) {
                    capturedEvents.add(event);
                }
            }
        };

        AuditSink dispatcherSink = new AuditSink() {
            @Override
            public void audit(String message) {
                // Direct InvocationContext sink already captures ctx.audit calls.
            }

            @Override
            public void audit(AuditEvent event) {
                if (event != null && !capturedEvents.contains(event)) {
                    capturedEvents.add(event);
                }
            }
        };

        RuleDispatcher.addAuditSink(dispatcherSink);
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
