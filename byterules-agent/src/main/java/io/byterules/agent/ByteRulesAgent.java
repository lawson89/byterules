package io.byterules.agent;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarFile;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class ByteRulesAgent {

    private static final Logger LOGGER = Logger.getLogger(ByteRulesAgent.class.getName());
    private static final String BOOTSTRAP_RESOURCE = "/META-INF/byterules-bootstrap.jar";
    private static final String BOOTSTRAP_PROBE_CLASS = "io.byterules.bootstrap.RuleDispatcher";
    private static final Object INIT_LOCK = new Object();

    private static ByteRulesRuntime activeRuntime;
    private static boolean shutdownHookRegistered = false;

    private ByteRulesAgent() {
    }

    public static void premain(String agentArgs, Instrumentation inst) {
        initialize(agentArgs, inst, "premain");
    }

    public static void agentmain(String agentArgs, Instrumentation inst) {
        initialize(agentArgs, inst, "agentmain");
    }

    public static boolean isInitialized() {
        synchronized (INIT_LOCK) {
            return activeRuntime != null;
        }
    }

    public static void shutdown() {
        synchronized (INIT_LOCK) {
            if (activeRuntime != null) {
                activeRuntime.shutdown();
                activeRuntime = null;
            }
        }
    }

    static ByteRulesRuntime getActiveRuntime() {
        synchronized (INIT_LOCK) {
            return activeRuntime;
        }
    }

    private static void initialize(String agentArgs, Instrumentation inst, String mode) {
        if (inst == null) {
            throw new IllegalArgumentException("Instrumentation must not be null");
        }
        AgentConfig config = AgentConfig.parse(agentArgs);
        ensureBootstrapJarInjected(inst);

        synchronized (INIT_LOCK) {
            if (activeRuntime != null) {
                LOGGER.log(
                        Level.INFO,
                        "ByteRules agent already initialized ({0}); reloading/reconfiguring rules",
                        mode);
                activeRuntime.reconfigureOrReload(config);
                return;
            }

            ByteRulesRuntime runtime = ByteRulesRuntime.start(inst, config);
            activeRuntime = runtime;
            registerShutdownHookIfNeeded();
            LOGGER.log(
                    Level.INFO,
                    "ByteRules agent initialized via {0} with rules {1}",
                    new Object[]{mode, config.getRulesFile()});
        }
    }

    private static void ensureBootstrapJarInjected(Instrumentation inst) {
        try {
            Class.forName(BOOTSTRAP_PROBE_CLASS, false, null);
            return;
        } catch (ClassNotFoundException ignored) {
            // Not yet on Bootstrap ClassLoader; inject embedded bootstrap JAR
        }

        try (InputStream stream = ByteRulesAgent.class.getResourceAsStream(BOOTSTRAP_RESOURCE)) {
            if (stream == null) {
                LOGGER.log(
                        Level.FINE,
                        "Embedded bootstrap JAR resource {0} not found; assuming classpath test mode",
                        BOOTSTRAP_RESOURCE);
                return;
            }
            Path tempJar = Files.createTempFile("byterules-bootstrap-", ".jar");
            tempJar.toFile().deleteOnExit();
            Files.copy(stream, tempJar, StandardCopyOption.REPLACE_EXISTING);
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
        Thread hook = new Thread(new Runnable() {
            @Override
            public void run() {
                shutdown();
            }
        }, "byterules-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
    }
}
