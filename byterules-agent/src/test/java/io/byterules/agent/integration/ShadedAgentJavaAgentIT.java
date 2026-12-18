package io.byterules.agent.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import io.byterules.testtargets.ShadedAgentProbeMain;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShadedAgentJavaAgentIT {

    @TempDir
    Path tempDir;

    @Test
    void verifiesShadedJarStructureAndRunsEndToEndWithJavaAgent() throws Exception {
        Path shadedJar = resolveShadedAgentJar();
        Path testClassesDir = resolveTestClassesDir();

        verifyShadedJarStructure(shadedJar);

        Path bundleDir = createProbeBundle(tempDir.resolve("probe-bundle"));

        ProcessResult standardResult = runProbeJvm(shadedJar, testClassesDir, bundleDir, false, "standard");
        assertEquals(0, standardResult.exitCode,
                "Standard probe JVM failed. Output:\n" + standardResult.output);
        assertTrue(standardResult.output.contains("PROBE_STANDARD_OK"),
                "Expected PROBE_STANDARD_OK in output:\n" + standardResult.output);

        ProcessResult testModeResult = runProbeJvm(shadedJar, testClassesDir, bundleDir, true, "test-mode");
        assertEquals(0, testModeResult.exitCode,
                "Test-mode probe JVM failed. Output:\n" + testModeResult.output);
        assertTrue(testModeResult.output.contains("PROBE_TEST_MODE_OK"),
                "Expected PROBE_TEST_MODE_OK in output:\n" + testModeResult.output);
    }

    private static void verifyShadedJarStructure(Path shadedJar) throws IOException {
        boolean hasBootstrapJar = false;
        boolean hasShadedEntries = false;
        boolean hasUnshadedByteBuddy = false;
        boolean hasUnshadedTomlj = false;
        boolean hasRootBootstrapClass = false;

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if ("META-INF/byterules-bootstrap.jar".equals(name)) {
                    hasBootstrapJar = true;
                }
                if (name.startsWith("io/byterules/shaded/")) {
                    hasShadedEntries = true;
                }
                if (name.startsWith("net/bytebuddy/")) {
                    hasUnshadedByteBuddy = true;
                }
                if (name.startsWith("org/tomlj/")) {
                    hasUnshadedTomlj = true;
                }
                if ("io/byterules/bootstrap/RuleDispatcher.class".equals(name)) {
                    hasRootBootstrapClass = true;
                }
            }
        }

        assertTrue(hasBootstrapJar, "Missing META-INF/byterules-bootstrap.jar in " + shadedJar);
        assertTrue(hasShadedEntries, "Missing relocated io/byterules/shaded/ entries in " + shadedJar);
        assertFalse(hasUnshadedByteBuddy, "Found unshaded net/bytebuddy/ entries in " + shadedJar);
        assertFalse(hasUnshadedTomlj, "Found unshaded org/tomlj/ entries in " + shadedJar);
        assertFalse(hasRootBootstrapClass, "Found unshaded io/byterules/bootstrap/RuleDispatcher.class at JAR root");
    }

    private static Path createProbeBundle(Path bundleDir) throws IOException {
        Path handlersDir = bundleDir.resolve("handlers");
        Path scriptsDir = bundleDir.resolve("scripts");
        Files.createDirectories(handlersDir);
        Files.createDirectories(scriptsDir);

        String q = String.valueOf('"');
        String manifest = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.it.probe'",
                "name = 'Integration Probe Bundle'",
                "version = '0.1.0'",
                "enabled = true",
                "default_mode = 'SECURITY'",
                "default_action = 'AUDIT'",
                "",
                "[[rules]]",
                "id = 'block-shell'",
                "classes = ['java.lang.ProcessBuilder']",
                "method = 'start'",
                "when = 'ENTRY'",
                "action = 'BLOCK'",
                "handler = 'handlers/BlockShellExecProbeHandler.java'",
                "",
                "[[rules]]",
                "id = 'block-jndi'",
                "supertype = 'javax.naming.Context'",
                "method = 'lookup'",
                "when = 'ENTRY'",
                "action = 'BLOCK'",
                "expr = " + q + "args != null && size(args) > 0 && args[0] != null && args[0].toString().startsWith('ldap://') ? 'Blocked remote JNDI: ' + args[0] : false" + q,
                "",
                "[[rules]]",
                "id = 'audit-op'",
                "classes = ['io.byterules.testtargets.ShadedAgentProbeMain$ProbeService']",
                "method = 'sensitiveOp'",
                "when = 'ENTRY'",
                "action = 'AUDIT'",
                "script = 'scripts/audit-op.jexl'",
                "",
                "[[rules]]",
                "id = 'inject-greet'",
                "classes = ['io.byterules.testtargets.ShadedAgentProbeMain$ProbeService']",
                "method = 'greet'",
                "when = 'EXIT'",
                "action = 'INJECT'",
                "expr = " + q + "ctx.setReturnValue('injected:' + args[0])" + q,
                "",
                "[[rules]]",
                "id = 'chaos-fault'",
                "classes = ['io.byterules.testtargets.ShadedAgentProbeMain$ProbeService']",
                "method = 'chaosCheck'",
                "when = 'ENTRY'",
                "mode = 'TEST'",
                "action = 'BLOCK'",
                "message = 'Chaos fault injected'",
                "expr = 'true'"
        ) + "\n";
        Files.write(bundleDir.resolve("bundle.toml"), manifest.getBytes(StandardCharsets.UTF_8));

        String javaHandler = String.join("\n",
                "import io.byterules.bootstrap.InvocationContext;",
                "import io.byterules.bootstrap.RuleHandler;",
                "",
                "public final class BlockShellExecProbeHandler implements RuleHandler {",
                "    public void onEnter(InvocationContext ctx) {",
                "        throw new SecurityException(" + q + "Shell execution blocked by shaded Janino handler" + q + ");",
                "    }",
                "}"
        ) + "\n";
        Files.write(handlersDir.resolve("BlockShellExecProbeHandler.java"), javaHandler.getBytes(StandardCharsets.UTF_8));

        String jexlScript = "'audited user=' + ctx.currentUser() + ' payload=' + args[0]\n";
        Files.write(scriptsDir.resolve("audit-op.jexl"), jexlScript.getBytes(StandardCharsets.UTF_8));

        return bundleDir;
    }

    private static ProcessResult runProbeJvm(
            Path shadedJar,
            Path testClassesDir,
            Path bundleDir,
            boolean testModeEnabled,
            String mode) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(resolveJavaExecutable().toString());
        if (testModeEnabled) {
            command.add("-Dbyterules.test.enabled=true");
        }
        command.add("-javaagent:" + shadedJar.toAbsolutePath() + "=bundles=" + bundleDir.toAbsolutePath() + ",watch=false");
        command.add("-cp");
        command.add(testClassesDir.toAbsolutePath().toString());
        command.add(ShadedAgentProbeMain.class.getName());
        command.add(mode);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();

        final ByteArrayOutputStream outputBuffer = new ByteArrayOutputStream();
        Thread readerThread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[1024];
                try (InputStream in = process.getInputStream()) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        outputBuffer.write(buffer, 0, read);
                    }
                } catch (IOException ignored) {
                }
            }
        });
        readerThread.setDaemon(true);
        readerThread.start();

        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            readerThread.join(2000);
            throw new AssertionError("Child JVM timed out after 30s. Partial output:\n"
                    + new String(outputBuffer.toByteArray(), StandardCharsets.UTF_8));
        }
        readerThread.join(2000);

        String output = new String(outputBuffer.toByteArray(), StandardCharsets.UTF_8);
        return new ProcessResult(process.exitValue(), output);
    }

    private static Path resolveJavaExecutable() {
        Path javaHome = Paths.get(System.getProperty("java.home"));
        String executableName;
        String osName = System.getProperty("os.name", "");
        if (osName.toLowerCase().contains("win")) {
            executableName = "java.exe";
        } else {
            executableName = "java";
        }
        Path candidate = javaHome.resolve("bin").resolve(executableName);
        if (Files.isExecutable(candidate)) {
            return candidate;
        }
        return Paths.get(executableName);
    }

    private static Path resolveShadedAgentJar() throws IOException {
        String configured = System.getProperty("byterules.shaded.agent.jar");
        if (configured != null && !configured.trim().isEmpty()) {
            Path path = Paths.get(configured);
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        Path targetDir = Paths.get("target");
        if (Files.isDirectory(targetDir)) {
            Path newest = null;
            long newestMillis = Long.MIN_VALUE;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(targetDir, "byterules-agent-*.jar")) {
                for (Path entry : stream) {
                    String fileName = entry.getFileName().toString();
                    if (!fileName.startsWith("original-") && !fileName.endsWith("-sources.jar")
                            && !fileName.endsWith("-javadoc.jar")) {
                        long modified = Files.getLastModifiedTime(entry).toMillis();
                        if (newest == null || modified > newestMillis) {
                            newest = entry;
                            newestMillis = modified;
                        }
                    }
                }
            }
            if (newest != null) {
                return newest;
            }
        }
        throw new IllegalStateException("Could not locate shaded byterules-agent JAR under target/ (run mvn verify)");
    }

    private static Path resolveTestClassesDir() {
        String configured = System.getProperty("byterules.test.classes.dir");
        if (configured != null && !configured.trim().isEmpty()) {
            Path path = Paths.get(configured);
            if (Files.isDirectory(path)) {
                return path;
            }
        }
        Path fallback = Paths.get("target", "test-classes");
        if (Files.isDirectory(fallback)) {
            return fallback;
        }
        throw new IllegalStateException("Could not locate test-classes directory" + File.separator);
    }

    private static final class ProcessResult {
        private final int exitCode;
        private final String output;

        private ProcessResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
