package io.byterules.agent.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.Collections;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import io.byterules.agent.TestResources;
import io.byterules.testtargets.ShadedAgentProbeMain;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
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

        try (DatagramSocket udpReceiver = new DatagramSocket(0, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}))) {
            udpReceiver.setSoTimeout(3000);
            ProcessResult standardResult = runProbeJvm(
                    shadedJar, testClassesDir, bundleDir, false, "standard", udpReceiver.getLocalPort());
            assertEquals(0, standardResult.exitCode,
                    "Standard probe JVM failed. Output:\n" + standardResult.output);
            assertTrue(standardResult.output.contains("PROBE_STANDARD_OK"),
                    "Expected PROBE_STANDARD_OK in output:\n" + standardResult.output);

            byte[] buf = new byte[8192];
            DatagramPacket packet = new DatagramPacket(buf, buf.length);
            udpReceiver.receive(packet);
            String udpJson = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
            assertTrue(udpJson.contains("'schemaVersion':1".replace((char) 39, '"')),
                    "Expected schemaVersion=1 in UDP packet: " + udpJson);
            assertTrue(udpJson.contains("'appName':'shaded-probe'".replace((char) 39, '"')),
                    "Expected appName in UDP packet: " + udpJson);
        }

        ProcessResult testModeResult = runProbeJvm(shadedJar, testClassesDir, bundleDir, true, "test-mode", 0);
        assertEquals(0, testModeResult.exitCode,
                "Test-mode probe JVM failed. Output:\n" + testModeResult.output);
        assertTrue(testModeResult.output.contains("PROBE_TEST_MODE_OK"),
                "Expected PROBE_TEST_MODE_OK in output:\n" + testModeResult.output);
    }

    @Test
    void validatesBundlesViaStandaloneJarCli() throws Exception {
        Path shadedJar = resolveShadedAgentJar();
        Path probeBundleDir = createProbeBundle(tempDir.resolve("cli-probe-bundle"));

        ProcessResult helpResult = runCliJvm(shadedJar, "--help");
        assertEquals(0, helpResult.exitCode, "CLI --help failed:\n" + helpResult.output);
        assertTrue(helpResult.output.contains("Usage:"), helpResult.output);

        ProcessResult standardResult = runCliJvm(shadedJar, "--validate", probeBundleDir.toString());
        assertEquals(0, standardResult.exitCode, "CLI --validate failed:\n" + standardResult.output);
        assertTrue(standardResult.output.contains("4 compiled rule(s)"), standardResult.output);

        ProcessResult testModeResult = runCliJvm(shadedJar, "--validate", "--test-mode", probeBundleDir.toString());
        assertEquals(0, testModeResult.exitCode, "CLI --validate --test-mode failed:\n" + testModeResult.output);
        assertTrue(testModeResult.output.contains("5 compiled rule(s)"), testModeResult.output);

        Path brokenBundleDir = TestResources.copyFiles(
                "fixtures/compiler/ruleset/broken",
                tempDir.resolve("cli-broken-bundle"),
                "bundle.toml");
        ProcessResult brokenResult = runCliJvm(shadedJar, "--validate", brokenBundleDir.toString());
        assertEquals(1, brokenResult.exitCode, "Expected exit code 1 for broken bundle:\n" + brokenResult.output);
        assertTrue(brokenResult.output.contains("Validation failed:"), brokenResult.output);

        ProcessResult usageErrorResult = runCliJvm(shadedJar, "--validate");
        assertEquals(2, usageErrorResult.exitCode, "Expected exit code 2 for missing path:\n" + usageErrorResult.output);
    }

    private static void verifyShadedJarStructure(Path shadedJar) throws IOException {
        boolean hasBootstrapJar = false;
        boolean hasShadedEntries = false;
        boolean hasUnshadedByteBuddy = false;
        boolean hasUnshadedTomlj = false;
        boolean hasRootBootstrapClass = false;
        boolean hasRootHelperClass = false;
        boolean embeddedHasRuleDispatcher = false;
        boolean embeddedHasHelpers = false;

        String mainClass = null;
        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            Manifest manifest = jarFile.getManifest();
            if (manifest != null) {
                mainClass = manifest.getMainAttributes().getValue("Main-Class");
            }
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if ("META-INF/byterules-bootstrap.jar".equals(name)) {
                    hasBootstrapJar = true;
                    try (InputStream is = jarFile.getInputStream(entry);
                            JarInputStream bootstrapStream = new JarInputStream(is)) {
                        JarEntry inner;
                        while ((inner = bootstrapStream.getNextJarEntry()) != null) {
                            String innerName = inner.getName();
                            if ("io/byterules/bootstrap/RuleDispatcher.class".equals(innerName)) {
                                embeddedHasRuleDispatcher = true;
                            }
                            if (innerName.startsWith("io/byterules/bootstrap/helpers/")) {
                                embeddedHasHelpers = true;
                            }
                        }
                    }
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
                if ("io/byterules/bootstrap/helpers/TextHelpers.class".equals(name)) {
                    hasRootHelperClass = true;
                }
            }
        }

        assertTrue(hasBootstrapJar, "Missing META-INF/byterules-bootstrap.jar in " + shadedJar);
        assertTrue(embeddedHasRuleDispatcher, "Missing io/byterules/bootstrap/RuleDispatcher.class in embedded bootstrap JAR");
        assertFalse(embeddedHasHelpers, "Found io/byterules/bootstrap/helpers/ inside embedded META-INF/byterules-bootstrap.jar");
        assertTrue(hasRootHelperClass, "Missing unshaded io/byterules/bootstrap/helpers/TextHelpers.class at shaded agent JAR root");
        assertTrue(hasShadedEntries, "Missing relocated io/byterules/shaded/ entries in " + shadedJar);
        assertFalse(hasUnshadedByteBuddy, "Found unshaded net/bytebuddy/ entries in " + shadedJar);
        assertFalse(hasUnshadedTomlj, "Found unshaded org/tomlj/ entries in " + shadedJar);
        assertFalse(hasRootBootstrapClass, "Found unshaded io/byterules/bootstrap/RuleDispatcher.class at JAR root");
        assertEquals("io.byterules.agent.cli.ByteRulesCli", mainClass, "Unexpected Main-Class in " + shadedJar);
    }

    private static Path createProbeBundle(Path bundleDir) throws IOException {
        return TestResources.copyFiles(
                "fixtures/shaded-it/probe-bundle",
                bundleDir,
                "bundle.toml",
                "handlers/BlockShellExecProbeHandler.java",
                "scripts/audit-op.jexl"
        );
    }

    private static ProcessResult runProbeJvm(
            Path shadedJar,
            Path testClassesDir,
            Path bundleDir,
            boolean testModeEnabled,
            String mode,
            int auditUdpPort) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(resolveJavaExecutable().toString());
        if (testModeEnabled) {
            command.add("-Dbyterules.test.enabled=true");
        }
        String agentArgs = "bundles=" + bundleDir.toAbsolutePath() + ",reload=manual";
        if (auditUdpPort > 0) {
            agentArgs = agentArgs + ",auditUdpPort=" + auditUdpPort + ",auditAppName=shaded-probe";
        }
        command.add("-javaagent:" + shadedJar.toAbsolutePath() + "=" + agentArgs);
        command.add("-cp");
        command.add(testClassesDir.toAbsolutePath().toString());
        command.add(ShadedAgentProbeMain.class.getName());
        command.add(mode);
        return executeJvm(command);
    }

    private static ProcessResult runCliJvm(Path shadedJar, String... cliArgs)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add(resolveJavaExecutable().toString());
        command.add("-jar");
        command.add(shadedJar.toAbsolutePath().toString());
        Collections.addAll(command, cliArgs);
        return executeJvm(command);
    }

    private static ProcessResult executeJvm(List<String> command) throws IOException, InterruptedException {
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
