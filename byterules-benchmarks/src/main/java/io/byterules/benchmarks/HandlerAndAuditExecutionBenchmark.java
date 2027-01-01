package io.byterules.benchmarks;

import io.byterules.agent.audit.UdpAuditSink;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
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
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * JMH benchmark suite measuring standalone handler invocation and loopback UDP audit sink overhead.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"-XX:+IgnoreUnrecognizedVMOptions", "-XX:+EnableDynamicAgentLoading"})
public class HandlerAndAuditExecutionBenchmark {

    private static final String TARGET_CLASS_NAME = BenchTarget.class.getName();
    private static final String JAVA_PASS_KEY = TARGET_CLASS_NAME + "#javaPass(java.lang.String,int)";
    private static final String JAVA_AUDIT_KEY = TARGET_CLASS_NAME + "#javaAudit(java.lang.String,int)";
    private static final String JEXL_PASS_KEY = TARGET_CLASS_NAME + "#jexlPass(java.lang.String,int)";

    private static final String JAVA_PASS_SIG = TARGET_CLASS_NAME + ".javaPass(String, int)";
    private static final String JAVA_AUDIT_SIG = TARGET_CLASS_NAME + ".javaAudit(String, int)";
    private static final String JEXL_PASS_SIG = TARGET_CLASS_NAME + ".jexlPass(String, int)";

    private Path tempBundleDir;
    private BenchTarget receiver;
    private Object[] callArgs;
    private AuditEvent preallocatedEvent;
    private UdpAuditSink udpAuditSink;
    private DatagramSocket drainSocket;
    private Thread drainThread;

    /** Initializes the Janino handler, JEXL handler, and loopback UDP audit sink fixtures. */
    @Setup(Level.Trial)
    public void setUp() throws IOException {
        BootstrapBenchmarkSupport.installAndEnsureBootstrap();
        tempBundleDir = Files.createTempDirectory("byterules-handler-bench-");
        writeBundleFixture(tempBundleDir);

        RuleSetCompiler compiler = new RuleSetCompiler();
        CompiledRuleSet ruleSet = compiler.compile(
                tempBundleDir,
                HandlerAndAuditExecutionBenchmark.class.getClassLoader(),
                false);

        RuleDispatcher.clearAuditListeners();
        RuleDispatcher.setAuditSink(BootstrapBenchmarkSupport.NO_OP_AUDIT_SINK);
        RuleDispatcher.setRegistry(ruleSet.getRegistry());

        receiver = new BenchTarget();
        callArgs = new Object[]{"order-42", Integer.valueOf(100)};
        preallocatedEvent = new AuditEvent(
                Instant.EPOCH,
                "io.byterules.bench",
                "udp-bench",
                "AUDIT",
                "BenchTarget#compute(String,int)",
                "alice",
                "benchmark-event");

        drainSocket = new DatagramSocket(0, InetAddress.getByName(UdpAuditSink.LOOPBACK_HOST));
        final DatagramSocket activeSocket = drainSocket;
        drainThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[UdpAuditSink.DEFAULT_MAX_DATAGRAM_BYTES];
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                while (!activeSocket.isClosed()) {
                    try {
                        activeSocket.receive(packet);
                    } catch (SocketException closed) {
                        return;
                    } catch (IOException ignored) {
                        // Continue draining until socket closes.
                    }
                }
            }
        }, "byterules-bench-udp-drain");
        drainThread.setDaemon(true);
        drainThread.start();

        udpAuditSink = new UdpAuditSink(
                drainSocket.getLocalPort(),
                "byterules-bench",
                65536,
                UdpAuditSink.DEFAULT_MAX_DATAGRAM_BYTES);
        udpAuditSink.start();
    }

    /** Stops the loopback UDP sink, drains the local receiver, and removes temporary bundle files. */
    @TearDown(Level.Trial)
    public void tearDown() {
        if (udpAuditSink != null) {
            udpAuditSink.stop();
            udpAuditSink = null;
        }
        if (drainSocket != null) {
            drainSocket.close();
            drainSocket = null;
        }
        if (drainThread != null) {
            try {
                drainThread.join(1000L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            drainThread = null;
        }
        RuleDispatcher.clearAuditListeners();
        RuleDispatcher.setRegistry(io.byterules.bootstrap.RuleRegistry.empty());
        RuleDispatcher.setAuditSink(null);
        ByteRulesStatus.reset();
        BootstrapBenchmarkSupport.deleteDirectoryQuietly(tempBundleDir);
        tempBundleDir = null;
    }

    /** Benchmarks a no-op pass-through Janino-compiled Java rule handler invocation. */
    @Benchmark
    public void janinoJavaPassThrough() throws Throwable {
        RuleDispatcher.onEnter(JAVA_PASS_KEY, BenchTarget.class, JAVA_PASS_SIG, receiver, callArgs);
    }

    /** Benchmarks a Janino-compiled Java rule handler that emits one audit event. */
    @Benchmark
    public void janinoJavaAuditEmit() throws Throwable {
        RuleDispatcher.onEnter(JAVA_AUDIT_KEY, BenchTarget.class, JAVA_AUDIT_SIG, receiver, callArgs);
    }

    /** Benchmarks a pass-through JEXL expression rule handler evaluation. */
    @Benchmark
    public void jexlExpressionPassThrough() throws Throwable {
        RuleDispatcher.onEnter(JEXL_PASS_KEY, BenchTarget.class, JEXL_PASS_SIG, receiver, callArgs);
    }

    /** Benchmarks non-blocking enqueue and loopback UDP send through {@link UdpAuditSink}. */
    @Benchmark
    public void udpAuditSinkEnqueueAndLoopbackSend() {
        udpAuditSink.audit(preallocatedEvent);
    }

    private static void writeBundleFixture(Path bundleDir) throws IOException {
        String javaPassSource =
                "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                        + "import io.byterules.bootstrap.InvocationContext;\n"
                        + "\n"
                        + "public final class PassThroughGuardHandler extends AbstractRuleHandler {\n"
                        + "    @Override\n"
                        + "    public void onEnter(InvocationContext ctx) {\n"
                        + "        String account = argString(ctx, 0);\n"
                        + "        long amount = argLong(ctx, 1, 0L);\n"
                        + "        if (amount > 1000L && account != null && account.startsWith(\"blocked:\")) {\n"
                        + "            enforce(ctx, \"Blocked account\");\n"
                        + "        }\n"
                        + "    }\n"
                        + "}\n";

        String javaAuditSource =
                "import io.byterules.bootstrap.AbstractRuleHandler;\n"
                        + "import io.byterules.bootstrap.InvocationContext;\n"
                        + "\n"
                        + "public final class AuditEmitHandler extends AbstractRuleHandler {\n"
                        + "    @Override\n"
                        + "    public void onEnter(InvocationContext ctx) {\n"
                        + "        audit(ctx, \"checked\");\n"
                        + "    }\n"
                        + "}\n";

        String manifest =
                "[bundle]\n"
                        + "id = \"io.byterules.bench.handlers\"\n"
                        + "name = \"Handler Benchmark Bundle\"\n"
                        + "version = \"1.0.0\"\n"
                        + "enabled = true\n"
                        + "default_mode = \"SECURITY\"\n"
                        + "default_action = \"AUDIT\"\n"
                        + "\n"
                        + "[[rules]]\n"
                        + "id = \"java-pass\"\n"
                        + "class = \"" + TARGET_CLASS_NAME + "\"\n"
                        + "method = \"javaPass\"\n"
                        + "when = \"ENTRY\"\n"
                        + "action = \"BLOCK\"\n"
                        + "handler = \"handlers/PassThroughGuardHandler.java\"\n"
                        + "\n"
                        + "[[rules]]\n"
                        + "id = \"java-audit\"\n"
                        + "class = \"" + TARGET_CLASS_NAME + "\"\n"
                        + "method = \"javaAudit\"\n"
                        + "when = \"ENTRY\"\n"
                        + "action = \"AUDIT\"\n"
                        + "handler = \"handlers/AuditEmitHandler.java\"\n"
                        + "\n"
                        + "[[rules]]\n"
                        + "id = \"jexl-pass\"\n"
                        + "class = \"" + TARGET_CLASS_NAME + "\"\n"
                        + "method = \"jexlPass\"\n"
                        + "when = \"ENTRY\"\n"
                        + "action = \"BLOCK\"\n"
                        + "message = \"Blocked by JEXL guardrail\"\n"
                        + "expr = \"ctx.argLong(1, 0) > 1000 && text.containsIgnoreCase(ctx.argString(0), 'admin') && !text.isBlank(user)\"\n";

        BootstrapBenchmarkSupport.writeUtf8(bundleDir.resolve("handlers/PassThroughGuardHandler.java"), javaPassSource);
        BootstrapBenchmarkSupport.writeUtf8(bundleDir.resolve("handlers/AuditEmitHandler.java"), javaAuditSource);
        BootstrapBenchmarkSupport.writeUtf8(bundleDir.resolve("bundle.toml"), manifest);
    }

    /** Fixture target class used when constructing synthetic {@link InvocationContext} instances. */
    public static final class BenchTarget {
        /** Returns a deterministic value computed from {@code account} and {@code amount}. */
        public int compute(String account, int amount) {
            return account.length() + amount;
        }
    }
}
