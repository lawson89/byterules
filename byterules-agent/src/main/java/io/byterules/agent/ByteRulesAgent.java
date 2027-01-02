package io.byterules.agent;

import io.byterules.agent.config.RuleFiles;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.jar.JarFile;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Java agent entrypoint for ByteRules supporting both static startup ({@link #premain}) and
 * dynamic attach ({@link #agentmain}).
 *
 * <p>Injects the embedded {@code byterules-bootstrap.jar} onto the bootstrap classloader when not
 * already visible, starts the runtime, and ignores duplicate {@code premain}/{@code agentmain}
 * attaches after initialization.
 */
public final class ByteRulesAgent {

    private static final Logger LOGGER = Logger.getLogger(ByteRulesAgent.class.getName());
    private static final String BOOTSTRAP_PROBE_CLASS = "io.byterules.bootstrap.RuleDispatcher";
    private static final Object INIT_LOCK = new Object();

    private static ByteRulesRuntime activeRuntime;
    private static boolean shutdownHookRegistered = false;

    private ByteRulesAgent() {
    }

    /**
     * Static JVM startup entrypoint invoked via {@code -javaagent}.
     *
     * @param agentArgs optional agent configuration string parsed by {@link AgentConfig#parse(String)}
     * @param inst the JVM {@link Instrumentation} instance
     */
    public static void premain(String agentArgs, Instrumentation inst) {
        initialize(agentArgs, inst, "premain");
    }

    /**
     * Dynamic JVM attach entrypoint. Initializes the runtime on first attach and ignores
     * subsequent duplicate attaches with a warning log.
     *
     * @param agentArgs optional agent configuration string parsed by {@link AgentConfig#parse(String)}
     * @param inst the JVM {@link Instrumentation} instance
     */
    public static void agentmain(String agentArgs, Instrumentation inst) {
        initialize(agentArgs, inst, "agentmain");
    }

    /** Returns {@code true} if the agent runtime is currently initialized and active. */
    public static boolean isInitialized() {
        synchronized (INIT_LOCK) {
            return activeRuntime != null;
        }
    }

    static boolean isWatchActive() {
        synchronized (INIT_LOCK) {
            return activeRuntime != null && activeRuntime.isWatchActive();
        }
    }

    /** Shuts down the active agent runtime, stops watchers/sinks, and clears instrumentation. */
    public static void shutdown() {
        synchronized (INIT_LOCK) {
            if (activeRuntime != null) {
                activeRuntime.shutdown();
                activeRuntime = null;
            }
        }
    }

    private static void initialize(String agentArgs, Instrumentation inst, String mode) {
        if (inst == null) {
            throw new IllegalArgumentException("Instrumentation must not be null");
        }

        synchronized (INIT_LOCK) {
            if (activeRuntime != null) {
                LOGGER.log(
                        Level.WARNING,
                        "ByteRules agent is already initialized; ignoring duplicate attach via {0}",
                        mode);
                return;
            }

            AgentConfig config = AgentConfig.parse(agentArgs);
            ensureBootstrapJarInjected(inst);
            ByteRulesRuntime runtime = ByteRulesRuntime.start(inst, config);
            activeRuntime = runtime;
            registerShutdownHookIfNeeded();
            if (config.isAuditUdpEnabled()) {
                LOGGER.log(
                        Level.INFO,
                        "ByteRules agent initialized via {0} with bundles {1} "
                                + "(reload={2}, auditStderr={3}, auditUdpPort={4})",
                        new Object[]{
                                mode,
                                config.getBundlePaths(),
                                config.getReloadPolicy(),
                                config.getAuditStderrMode(),
                                config.getAuditUdpPort()
                        });
            } else {
                LOGGER.log(
                        Level.INFO,
                        "ByteRules agent initialized via {0} with bundles {1} (reload={2}, auditStderr={3})",
                        new Object[]{
                                mode,
                                config.getBundlePaths(),
                                config.getReloadPolicy(),
                                config.getAuditStderrMode()
                        });
            }
        }
    }

    private static void ensureBootstrapJarInjected(Instrumentation inst) {
        try {
            Class.forName(BOOTSTRAP_PROBE_CLASS, false, null);
            return;
        } catch (ClassNotFoundException ignored) {
            // Not yet on Bootstrap ClassLoader; inject embedded bootstrap JAR
        }

        try {
            Path tempJar = RuleFiles.extractEmbeddedBootstrapJar(ByteRulesAgent.class);
            if (tempJar == null) {
                LOGGER.log(
                        Level.FINE,
                        "Embedded bootstrap JAR resource {0} not found; assuming classpath test mode",
                        RuleFiles.EMBEDDED_BOOTSTRAP_JAR_RESOURCE);
                return;
            }
            tempJar.toFile().deleteOnExit();
            inst.appendToBootstrapClassLoaderSearch(new JarFile(tempJar.toFile()));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to inject embedded byterules-bootstrap.jar", ex);
        }
    }

    private static void registerShutdownHookIfNeeded() {
        if (shutdownHookRegistered) {
            return;
        }
        shutdownHookRegistered = true;
        Thread hook = new Thread(ByteRulesAgent::shutdown, "byterules-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
    }
}
