package io.byterules.agent.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.CodeSource;
import java.util.Objects;

public final class ByteRulesCli {

    private static final String BOOTSTRAP_PROBE_CLASS = "io.byterules.bootstrap.RuleHandler";
    private static final String BOOTSTRAP_RESOURCE = "/META-INF/byterules-bootstrap.jar";
    private static final String VALIDATOR_CLASS = "io.byterules.agent.cli.BundleValidator";

    private ByteRulesCli() {
    }

    public static void main(String[] args) {
        int exitCode = run(args, System.out, System.err);
        System.exit(exitCode);
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        Objects.requireNonNull(out, "out must not be null");
        Objects.requireNonNull(err, "err must not be null");

        ClassLoader selfLoader = ByteRulesCli.class.getClassLoader();
        if (isBootstrapPresent(selfLoader)) {
            return invokeValidator(selfLoader, args, out, err);
        }

        Path tempBootstrapJar = null;
        try {
            tempBootstrapJar = extractEmbeddedBootstrapJar();
            URL bootstrapJarUrl = tempBootstrapJar.toUri().toURL();
            URL agentJarUrl = resolveAgentJarUrl();

            Thread currentThread = Thread.currentThread();
            ClassLoader previousContextLoader = currentThread.getContextClassLoader();
            try (URLClassLoader isolatedLoader = new URLClassLoader(
                    new URL[] {bootstrapJarUrl, agentJarUrl},
                    resolveIsolatedParent())) {
                currentThread.setContextClassLoader(isolatedLoader);
                return invokeValidator(isolatedLoader, args, out, err);
            } finally {
                currentThread.setContextClassLoader(previousContextLoader);
            }
        } catch (Exception ex) {
            err.println("Error: Failed to initialize ByteRules CLI runtime: " + ex.getMessage());
            return 1;
        } finally {
            if (tempBootstrapJar != null) {
                try {
                    Files.deleteIfExists(tempBootstrapJar);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static boolean isBootstrapPresent(ClassLoader loader) {
        try {
            Class.forName(BOOTSTRAP_PROBE_CLASS, false, loader);
            return true;
        } catch (ClassNotFoundException ex) {
            return false;
        }
    }

    private static Path extractEmbeddedBootstrapJar() throws IOException {
        try (InputStream stream = ByteRulesCli.class.getResourceAsStream(BOOTSTRAP_RESOURCE)) {
            if (stream == null) {
                throw new IOException("Embedded bootstrap JAR not found at " + BOOTSTRAP_RESOURCE);
            }
            Path tempFile = Files.createTempFile("byterules-bootstrap-", ".jar");
            Files.copy(stream, tempFile, StandardCopyOption.REPLACE_EXISTING);
            return tempFile;
        }
    }

    private static URL resolveAgentJarUrl() {
        CodeSource codeSource = ByteRulesCli.class.getProtectionDomain().getCodeSource();
        if (codeSource == null || codeSource.getLocation() == null) {
            throw new IllegalStateException("Unable to locate agent JAR CodeSource URL");
        }
        return codeSource.getLocation();
    }

    private static ClassLoader resolveIsolatedParent() {
        ClassLoader systemLoader = ClassLoader.getSystemClassLoader();
        if (systemLoader == null) {
            return null;
        }
        return systemLoader.getParent();
    }

    private static int invokeValidator(
            ClassLoader loader,
            String[] args,
            PrintStream out,
            PrintStream err) {
        try {
            Class<?> validatorClass = Class.forName(VALIDATOR_CLASS, true, loader);
            Method runCliMethod = validatorClass.getMethod(
                    "runCli",
                    String[].class,
                    PrintStream.class,
                    PrintStream.class);
            Object result = runCliMethod.invoke(null, args, out, err);
            if (result instanceof Integer) {
                return (Integer) result;
            }
            err.println("Error: Unexpected return type from BundleValidator.runCli");
            return 1;
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            String message;
            if (cause != null && cause.getMessage() != null) {
                message = cause.getMessage();
            } else {
                message = ex.getMessage();
            }
            err.println("Error: Validation runner threw an exception: " + message);
            return 1;
        } catch (ReflectiveOperationException ex) {
            err.println("Error: Failed to invoke BundleValidator: " + ex.getMessage());
            return 1;
        }
    }
}
