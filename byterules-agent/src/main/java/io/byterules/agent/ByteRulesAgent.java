package io.byterules.agent;

import io.byterules.bootstrap.ByteRulesStatus;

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

    public static final String ACTIVE_SYSTEM_PROPERTY = ByteRulesStatus.ACTIVE_SYSTEM_PROPERTY;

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

    static boolean isWatchActive() {
        synchronized (INIT_LOCK) {
            return activeRuntime != null && activeRuntime.isWatchActive();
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

    private static void initialize(String agentArgs, Instrumentation inst, String mode) {
        if (inst == null) {
            throw new IllegalArgumentException("Instrumentation must not be null");
        }

        synchronized (INIT_LOCK) {
            if (activeRuntime != null) {
                if (activeRuntime.getReloadPolicy() == ReloadPolicy.NONE) {
                    LOGGER.log(
                            Level.WARNING,
                            "ByteRules agent reload/reconfiguration via {0} rejected: reload policy is NONE",
                            mode);
                    return;
                }
                ReloadPolicy currentPolicy = activeRuntime.getReloadPolicy();
                if ((agentArgs == null || agentArgs.trim().isEmpty())
                        && (currentPolicy == ReloadPolicy.MANUAL || currentPolicy == ReloadPolicy.WATCH)) {
                    LOGGER.log(
                            Level.INFO,
                            "ByteRules agent already initialized ({0}); reloading existing bundles under reload={1}",
                            new Object[]{mode, currentPolicy});
                    activeRuntime.reloadExistingBundles();
                    return;
                }
                AgentConfig config = AgentConfig.parse(agentArgs);
                LOGGER.log(
                        Level.INFO,
                        "ByteRules agent already initialized ({0}); reloading/reconfiguring rules",
                        mode);
                activeRuntime.reconfigureOrReload(config);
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
                        "ByteRules agent initialized via {0} with bundles {1} (reload={2}, jmx={3}, auditUdpPort={4})",
                        new Object[]{
                                mode,
                                config.getBundlePaths(),
                                config.getReloadPolicy(),
                                config.isJmxEnabled(),
                                config.getAuditUdpPort()
                        });
            } else {
                LOGGER.log(
                        Level.INFO,
                        "ByteRules agent initialized via {0} with bundles {1} (reload={2}, jmx={3})",
                        new Object[]{mode, config.getBundlePaths(), config.getReloadPolicy(), config.isJmxEnabled()});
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
        Thread hook = new Thread(ByteRulesAgent::shutdown, "byterules-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
    }
}
