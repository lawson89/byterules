package io.byterules.benchmarks;

import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.runtime.DynamicRuleManager;
import io.byterules.agent.runtime.ReloadResult;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleRegistry;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * JMH benchmark suite comparing uninstrumented calls against Byte Buddy-instrumented dispatch
 * paths across empty, unmatched, Java, and JEXL rule registries.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"-XX:+IgnoreUnrecognizedVMOptions", "-XX:+EnableDynamicAgentLoading"})
public class InstrumentationDispatchBenchmark {

    private static final String ACCOUNT = "order-42";
    private static final int AMOUNT = 100;

    private UninstrumentedTarget uninstrumentedTarget;

    /** Initializes the uninstrumented baseline target instance. */
    @Setup(Level.Trial)
    public void setUpBaseline() {
        uninstrumentedTarget = new UninstrumentedTarget();
    }

    /** Benchmarks a direct call on an uninstrumented target method. */
    @Benchmark
    public int baselineUninstrumented() {
        return uninstrumentedTarget.compute(ACCOUNT, AMOUNT);
    }

    /** Benchmarks an instrumented target when the active registry is empty. */
    @Benchmark
    public int instrumentedEmptyRegistry(EmptyRegistryState state) {
        return state.target.compute(ACCOUNT, AMOUNT);
    }

    /** Benchmarks an instrumented target whose key does not match any active rule. */
    @Benchmark
    public int instrumentedUnmatchedTargetKey(ActiveRegistryState state) {
        return state.unmatchedTarget.compute(ACCOUNT, AMOUNT);
    }

    /** Benchmarks an instrumented target matched by a Janino-compiled Java handler. */
    @Benchmark
    public int instrumentedMatchedJavaHandler(ActiveRegistryState state) {
        return state.javaTarget.compute(ACCOUNT, AMOUNT);
    }

    /** Benchmarks an instrumented target matched by a JEXL expression handler. */
    @Benchmark
    public int instrumentedMatchedJexlHandler(ActiveRegistryState state) {
        return state.jexlTarget.compute(ACCOUNT, AMOUNT);
    }

    /** JMH state holding an instrumented target backed by an empty rule registry. */
    @State(Scope.Benchmark)
    public static class EmptyRegistryState {
        private Path tempBundleDir;
        private DynamicRuleManager ruleManager;
        EmptyRegistryInstrumentedTarget target;

        /** Installs an empty rule registry on {@link EmptyRegistryInstrumentedTarget}. */
        @Setup(Level.Trial)
        public void setUp() throws IOException {
            Instrumentation inst = BootstrapBenchmarkSupport.installAndEnsureBootstrap();
            tempBundleDir = Files.createTempDirectory("byterules-empty-bench-");
            writeInstrumentationBundle(tempBundleDir, true);

            ruleManager = new DynamicRuleManager(inst, tempBundleDir);
            ReloadResult result = ruleManager.reload();
            if (!result.isSuccess()) {
                throw new IllegalStateException("Failed to instrument empty-registry target: " + result.getErrorMessage());
            }

            RuleDispatcher.clearAuditListeners();
            RuleDispatcher.setAuditSink(BootstrapBenchmarkSupport.NO_OP_AUDIT_SINK);
            RuleDispatcher.setRegistry(RuleRegistry.empty());
            target = new EmptyRegistryInstrumentedTarget();
        }

        /** Shuts down the empty-registry runtime and removes temporary bundle files. */
        @TearDown(Level.Trial)
        public void tearDown() {
            cleanupRuntime(ruleManager, tempBundleDir);
            ruleManager = null;
            tempBundleDir = null;
        }
    }

    /** JMH state holding instrumented targets backed by active Java and JEXL rules. */
    @State(Scope.Benchmark)
    public static class ActiveRegistryState {
        private Path tempInstrumentDir;
        private Path tempActiveDir;
        private DynamicRuleManager ruleManager;
        UnmatchedTargetKeyInstrumentedTarget unmatchedTarget;
        JavaRuleInstrumentedTarget javaTarget;
        JexlRuleInstrumentedTarget jexlTarget;

        /** Installs active Java and JEXL rule handlers on the benchmark target fixtures. */
        @Setup(Level.Trial)
        public void setUp() throws IOException {
            Instrumentation inst = BootstrapBenchmarkSupport.installAndEnsureBootstrap();
            tempInstrumentDir = Files.createTempDirectory("byterules-inst-bench-");
            tempActiveDir = Files.createTempDirectory("byterules-active-bench-");

            writeInstrumentationBundle(tempInstrumentDir, true);
            writeInstrumentationBundle(tempActiveDir, false);

            ruleManager = new DynamicRuleManager(inst, tempInstrumentDir);
            ReloadResult result = ruleManager.reload();
            if (!result.isSuccess()) {
                throw new IllegalStateException("Failed to instrument active benchmark targets: " + result.getErrorMessage());
            }

            RuleSetCompiler compiler = new RuleSetCompiler();
            CompiledRuleSet activeRuleSet = compiler.compile(
                    tempActiveDir,
                    InstrumentationDispatchBenchmark.class.getClassLoader(),
                    false);

            RuleDispatcher.clearAuditListeners();
            RuleDispatcher.setAuditSink(BootstrapBenchmarkSupport.NO_OP_AUDIT_SINK);
            RuleDispatcher.setRegistry(activeRuleSet.getRegistry());

            unmatchedTarget = new UnmatchedTargetKeyInstrumentedTarget();
            javaTarget = new JavaRuleInstrumentedTarget();
            jexlTarget = new JexlRuleInstrumentedTarget();
        }

        /** Shuts down the active-registry runtime and removes temporary bundle files. */
        @TearDown(Level.Trial)
        public void tearDown() {
            cleanupRuntime(ruleManager, tempInstrumentDir);
            BootstrapBenchmarkSupport.deleteDirectoryQuietly(tempActiveDir);
            ruleManager = null;
            tempInstrumentDir = null;
            tempActiveDir = null;
        }
    }

    private static void cleanupRuntime(DynamicRuleManager ruleManager, Path bundleDir) {
        if (ruleManager != null) {
            ruleManager.shutdown();
        }
        RuleDispatcher.clearAuditListeners();
        RuleDispatcher.setRegistry(RuleRegistry.empty());
        RuleDispatcher.setAuditSink(null);
        ByteRulesStatus.reset();
        BootstrapBenchmarkSupport.deleteDirectoryQuietly(bundleDir);
    }

    private static void writeInstrumentationBundle(Path bundleDir, boolean includeUnmatchedAndEmpty) throws IOException {
        String javaHandlerSource =
                "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                        + "import io.byterules.bootstrap.InvocationContext;\n"
                        + "\n"
                        + "public final class AccountGuardHandler extends AbstractRuleHandler {\n"
                        + "    @Override\n"
                        + "    public void onEnter(InvocationContext ctx) {\n"
                        + "        String account = argString(ctx, 0);\n"
                        + "        long amount = argLong(ctx, 1, 0L);\n"
                        + "        if (amount > 1000L && account != null && account.startsWith(\"blocked:\")) {\n"
                        + "            enforce(ctx, \"Blocked account\");\n"
                        + "        }\n"
                        + "    }\n"
                        + "}\n";

        StringBuilder manifest = new StringBuilder();
        manifest.append("[bundle]\n");
        manifest.append("id = \"io.byterules.bench.dispatch\"\n");
        manifest.append("name = \"Dispatch Benchmark Bundle\"\n");
        manifest.append("version = \"1.0.0\"\n");
        manifest.append("enabled = true\n");
        manifest.append("default_mode = \"SECURITY\"\n");
        manifest.append("default_action = \"BLOCK\"\n\n");

        if (includeUnmatchedAndEmpty) {
            manifest.append("[[rules]]\n");
            manifest.append("id = \"empty-registry-target\"\n");
            manifest.append("class = \"").append(EmptyRegistryInstrumentedTarget.class.getName()).append("\"\n");
            manifest.append("method = \"compute\"\n");
            manifest.append("when = \"ENTRY\"\n");
            manifest.append("action = \"BLOCK\"\n");
            manifest.append("handler = \"handlers/AccountGuardHandler.java\"\n\n");

            manifest.append("[[rules]]\n");
            manifest.append("id = \"unmatched-target-key\"\n");
            manifest.append("class = \"").append(UnmatchedTargetKeyInstrumentedTarget.class.getName()).append("\"\n");
            manifest.append("method = \"compute\"\n");
            manifest.append("when = \"ENTRY\"\n");
            manifest.append("action = \"BLOCK\"\n");
            manifest.append("handler = \"handlers/AccountGuardHandler.java\"\n\n");
        }

        manifest.append("[[rules]]\n");
        manifest.append("id = \"matched-java-handler\"\n");
        manifest.append("class = \"").append(JavaRuleInstrumentedTarget.class.getName()).append("\"\n");
        manifest.append("method = \"compute\"\n");
        manifest.append("when = \"ENTRY\"\n");
        manifest.append("action = \"BLOCK\"\n");
        manifest.append("handler = \"handlers/AccountGuardHandler.java\"\n\n");

        manifest.append("[[rules]]\n");
        manifest.append("id = \"matched-jexl-handler\"\n");
        manifest.append("class = \"").append(JexlRuleInstrumentedTarget.class.getName()).append("\"\n");
        manifest.append("method = \"compute\"\n");
        manifest.append("when = \"ENTRY\"\n");
        manifest.append("action = \"BLOCK\"\n");
        manifest.append("message = \"Blocked by JEXL guardrail\"\n");
        manifest.append("expr = \"ctx.argLong(1, 0) > 1000 && text.containsIgnoreCase(ctx.argString(0), 'admin')\"\n");

        BootstrapBenchmarkSupport.writeUtf8(bundleDir.resolve("handlers/AccountGuardHandler.java"), javaHandlerSource);
        BootstrapBenchmarkSupport.writeUtf8(bundleDir.resolve("bundle.toml"), manifest.toString());
    }

    /** Uninstrumented baseline target fixture. */
    public static final class UninstrumentedTarget {
        /** Computes a deterministic checksum from {@code account} and {@code amount}. */
        public int compute(String account, int amount) {
            return account.length() + amount;
        }
    }

    /** Target fixture instrumented with an empty rule registry. */
    public static final class EmptyRegistryInstrumentedTarget {
        /** Computes a deterministic checksum from {@code account} and {@code amount}. */
        public int compute(String account, int amount) {
            return account.length() + amount;
        }
    }

    /** Target fixture instrumented with an unmatched target key. */
    public static final class UnmatchedTargetKeyInstrumentedTarget {
        /** Computes a deterministic checksum from {@code account} and {@code amount}. */
        public int compute(String account, int amount) {
            return account.length() + amount;
        }
    }

    /** Target fixture instrumented with a matched Java rule handler. */
    public static final class JavaRuleInstrumentedTarget {
        /** Computes a deterministic checksum from {@code account} and {@code amount}. */
        public int compute(String account, int amount) {
            return account.length() + amount;
        }
    }

    /** Target fixture instrumented with a matched JEXL rule handler. */
    public static final class JexlRuleInstrumentedTarget {
        /** Computes a deterministic checksum from {@code account} and {@code amount}. */
        public int compute(String account, int amount) {
            return account.length() + amount;
        }
    }
}
