package io.byterules.demo;

import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.demo.audit.AuditLogBuffer;
import io.byterules.demo.bundle.BundleManager;
import io.byterules.demo.web.DemoServer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.CountDownLatch;

/**
 * Main entrypoint for the ByteRules interactive demo web application.
 */
public final class DemoApplication {

    private static final int DEFAULT_PORT = 8080;

    private DemoApplication() {
    }

    /**
     * Starts the loopback demo HTTP server and registers the {@link AuditLogBuffer} sink with
     * {@link RuleDispatcher}.
     *
     * @param args optional CLI arguments (port, bundles directory)
     * @throws Exception if server initialization fails
     */
    public static void main(String[] args) throws Exception {
        int port = parsePort(args);
        Path bundlesDir = resolveBundlesDir(args);

        AuditLogBuffer auditBuffer = new AuditLogBuffer();
        RuleDispatcher.setAuditSink(auditBuffer);

        BundleManager bundleManager = new BundleManager(bundlesDir);
        final DemoServer server = new DemoServer(port, bundleManager, auditBuffer);
        final CountDownLatch shutdownLatch = new CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                server.close();
                shutdownLatch.countDown();
            }
        }, "byterules-demo-shutdown"));

        server.start();

        AgentStatus status = ByteRulesStatus.current();
        System.out.println("============================================================");
        System.out.println("ByteRules Interactive Demo");
        System.out.println("URL          : http://localhost:" + server.getPort());
        System.out.println("Bundles dir  : " + bundlesDir.toAbsolutePath().normalize());
        System.out.println("Agent active : " + status.isActive());
        System.out.println("Active rules : " + status.getActiveRuleCount()
                + " across " + status.getActiveBundleCount() + " bundle(s)");
        System.out.println("TEST mode    : " + Boolean.parseBoolean(System.getProperty("byterules.test.enabled", "false")));
        System.out.println("Press Ctrl+C to stop.");
        System.out.println("============================================================");

        shutdownLatch.await();
    }

    static int parsePort(String[] args) {
        String prop = System.getProperty("byterules.demo.port");
        int port = DEFAULT_PORT;
        if (prop != null && !prop.trim().isEmpty()) {
            port = Integer.parseInt(prop.trim());
        }
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (arg.startsWith("--port=")) {
                    port = Integer.parseInt(arg.substring("--port=".length()).trim());
                } else if ("--port".equals(arg) && i + 1 < args.length) {
                    port = Integer.parseInt(args[i + 1].trim());
                    i++;
                }
            }
        }
        return port;
    }

    static Path resolveBundlesDir(String[] args) {
        String explicit = System.getProperty("byterules.demo.bundles");
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (arg.startsWith("--bundles=")) {
                    explicit = arg.substring("--bundles=".length()).trim();
                } else if ("--bundles".equals(arg) && i + 1 < args.length) {
                    explicit = args[i + 1].trim();
                    i++;
                }
            }
        }
        if (explicit != null && !explicit.trim().isEmpty()) {
            return Paths.get(explicit.trim()).toAbsolutePath().normalize();
        }
        Path local = Paths.get("bundles");
        if (Files.isDirectory(local)) {
            return local.toAbsolutePath().normalize();
        }
        Path repoRelative = Paths.get("examples", "byterules-demo", "bundles");
        if (Files.isDirectory(repoRelative)) {
            return repoRelative.toAbsolutePath().normalize();
        }
        return local.toAbsolutePath().normalize();
    }
}
