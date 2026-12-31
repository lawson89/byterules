package io.byterules.benchmarks;

import io.byterules.agent.config.RuleFiles;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.agent.ByteBuddyAgent;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.CodeSource;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

final class BootstrapBenchmarkSupport {

    static final AuditSink NO_OP_AUDIT_SINK = new AuditSink() {
        @Override
        public void audit(String message) {
            // Intentionally zero-allocation no-op for microbenchmarking.
        }

        @Override
        public void audit(AuditEvent event) {
            // Intentionally zero-allocation no-op for microbenchmarking.
        }
    };

    private static final String RULE_DISPATCHER_CLASS = "io.byterules.bootstrap.RuleDispatcher";
    private static final String BOOTSTRAP_PACKAGE_PREFIX = "io/byterules/bootstrap/";

    private BootstrapBenchmarkSupport() {
    }

    static synchronized Instrumentation installAndEnsureBootstrap() {
        Instrumentation inst = ByteBuddyAgent.install();
        if (isBootstrapVisible()) {
            return inst;
        }
        if (isAppClassLoaderVisible()) {
            // In a standalone uber-JAR (java -jar benchmarks.jar), byterules-bootstrap is already
            // present on the app classloader. Avoid appending a second copy onto the bootstrap
            // classloader, which would trigger a LinkageError for AuditSink/RuleRegistry/etc.
            return inst;
        }
        try {
            Path bootstrapJar = RuleFiles.extractEmbeddedBootstrapJar(BootstrapBenchmarkSupport.class);
            if (bootstrapJar == null) {
                bootstrapJar = buildBootstrapJarFromCodeSource();
            }
            bootstrapJar.toFile().deleteOnExit();
            inst.appendToBootstrapClassLoaderSearch(new JarFile(bootstrapJar.toFile()));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to inject byterules-bootstrap onto the Bootstrap ClassLoader", ex);
        }
        if (!isBootstrapVisible()) {
            throw new IllegalStateException("io.byterules.bootstrap.RuleDispatcher is still not visible on the Bootstrap ClassLoader");
        }
        return inst;
    }

    private static boolean isBootstrapVisible() {
        try {
            Class.forName(RULE_DISPATCHER_CLASS, false, null);
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    private static boolean isAppClassLoaderVisible() {
        ClassLoader loader = BootstrapBenchmarkSupport.class.getClassLoader();
        if (loader == null) {
            return false;
        }
        try {
            Class.forName(RULE_DISPATCHER_CLASS, false, loader);
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    private static Path buildBootstrapJarFromCodeSource() throws IOException {
        CodeSource codeSource = RuleDispatcher.class.getProtectionDomain().getCodeSource();
        if (codeSource == null || codeSource.getLocation() == null) {
            throw new IllegalStateException("Cannot locate byterules-bootstrap classes for Bootstrap ClassLoader injection");
        }
        URL location = codeSource.getLocation();
        final Path sourcePath;
        try {
            sourcePath = Paths.get(location.toURI());
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid CodeSource URI for byterules-bootstrap: " + location, ex);
        }
        if (Files.isRegularFile(sourcePath)) {
            Path tempJar = Files.createTempFile("byterules-bootstrap-bench-", ".jar");
            Files.copy(sourcePath, tempJar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return tempJar;
        }
        if (!Files.isDirectory(sourcePath)) {
            throw new IllegalStateException("Unsupported CodeSource location for byterules-bootstrap: " + sourcePath);
        }
        final Path tempJar = Files.createTempFile("byterules-bootstrap-bench-", ".jar");
        final Path packageDir = sourcePath.resolve(BOOTSTRAP_PACKAGE_PREFIX);
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(tempJar))) {
            Files.walkFileTree(packageDir, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    String fileName = file.getFileName().toString();
                    if (!fileName.endsWith(".class")) {
                        return FileVisitResult.CONTINUE;
                    }
                    String entryName = sourcePath.relativize(file).toString().replace('\\', '/');
                    if (entryName.startsWith("io/byterules/bootstrap/helpers/")) {
                        return FileVisitResult.CONTINUE;
                    }
                    jos.putNextEntry(new JarEntry(entryName));
                    try (InputStream in = Files.newInputStream(file)) {
                        byte[] buffer = new byte[4096];
                        int read = in.read(buffer);
                        while (read >= 0) {
                            jos.write(buffer, 0, read);
                            read = in.read(buffer);
                        }
                    }
                    jos.closeEntry();
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(tempJar);
            throw ex;
        }
        return tempJar;
    }

    static void writeUtf8(Path file, String content) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(file, content.getBytes("UTF-8"));
    }

    static void deleteDirectoryQuietly(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup of temp benchmark directories.
        }
    }
}
