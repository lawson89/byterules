package io.byterules.agent.config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

public final class RuleFiles {

    public static final String EMBEDDED_BOOTSTRAP_JAR_RESOURCE = "/META-INF/byterules-bootstrap.jar";

    private RuleFiles() {
    }

    static String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed;
    }

    public static List<String> splitPathTokens(String rawValue) {
        return splitPathTokens(rawValue, File.pathSeparatorChar);
    }

    public static List<String> splitPathTokens(String rawValue, char pathSeparatorChar) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] segments = rawValue.split(Pattern.quote(String.valueOf(pathSeparatorChar)));
        List<String> tokens = new ArrayList<>(segments.length);
        for (String segment : segments) {
            String trimmed = segment.trim();
            if (!trimmed.isEmpty()) {
                tokens.add(trimmed);
            }
        }
        return Collections.unmodifiableList(tokens);
    }

    public static Path extractEmbeddedBootstrapJar(Class<?> anchorClass) throws IOException {
        try (InputStream in = anchorClass.getResourceAsStream(EMBEDDED_BOOTSTRAP_JAR_RESOURCE)) {
            if (in == null) {
                return null;
            }
            Path tempJar = Files.createTempFile("byterules-bootstrap-", ".jar");
            try {
                Files.copy(in, tempJar, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException ex) {
                Files.deleteIfExists(tempJar);
                throw ex;
            }
            return tempJar;
        }
    }

    public static List<Path> normalizeBundlePaths(List<Path> paths) {
        if (paths == null || paths.isEmpty()) {
            throw new IllegalArgumentException("bundlePaths must not be null or empty");
        }
        List<Path> normalized = new ArrayList<>(paths.size());
        for (Path path : paths) {
            Objects.requireNonNull(path, "bundlePath element must not be null");
            normalized.add(path.toAbsolutePath().normalize());
        }
        return Collections.unmodifiableList(normalized);
    }

    /**
     * Validates that {@code rawPath} is a normalized relative path contained inside
     * {@code baseDirectory} (including symlink and existing-ancestor real-path checks).
     */
    public static Path validateRelativePath(
            String rawPath,
            String key,
            String contextSuffix,
            Path baseDirectory) {
        final Path path;
        try {
            path = Paths.get(rawPath);
        } catch (InvalidPathException e) {
            throw new RuleConfigException(
                    "Key '" + key + "' is not a valid path in " + contextSuffix, e);
        }
        if (path.isAbsolute()) {
            throw new RuleConfigException(
                    "Key '" + key + "' must be a relative path within the bundle directory in "
                            + contextSuffix);
        }
        Path normalized = path.normalize();
        if (normalized.startsWith("..")) {
            throw new RuleConfigException(
                    "Key '" + key + "' must not escape the bundle directory via '..' in "
                            + contextSuffix);
        }
        if (baseDirectory != null) {
            Path resolved = baseDirectory.resolve(normalized).normalize();
            if (!resolved.startsWith(baseDirectory)) {
                throw new RuleConfigException(
                        "Key '" + key + "' escapes bundle directory '" + baseDirectory + "' in "
                                + contextSuffix);
            }
            if (Files.exists(baseDirectory)) {
                verifyRealPathContainment(baseDirectory, resolved, key, contextSuffix);
            }
        }
        return normalized;
    }

    /**
     * Validates {@code rawPath} relative to {@code baseDirectory} and returns the normalized
     * resolved path (or the normalized relative path when {@code baseDirectory} is null).
     */
    public static Path resolveContainedPath(
            String rawPath,
            String key,
            String contextSuffix,
            Path baseDirectory) {
        Path normalized = validateRelativePath(rawPath, key, contextSuffix, baseDirectory);
        if (baseDirectory == null) {
            return normalized;
        }
        return baseDirectory.resolve(normalized).normalize();
    }

    /**
     * Verifies that an existing candidate file's real path remains within {@code realBase},
     * throwing an exception created by {@code exceptionFactory} if it escapes or cannot be resolved.
     */
    public static void verifyResolvedFileContainment(
            Path realBase,
            Path baseDirectory,
            Path candidateFile,
            String description,
            BiFunction<String, Throwable, ? extends RuntimeException> exceptionFactory) {
        try {
            Path realCandidate = candidateFile.toRealPath();
            if (!realCandidate.startsWith(realBase)) {
                throw exceptionFactory.apply(
                        description + " escapes bundle directory '" + baseDirectory
                                + "' via symbolic link",
                        null);
            }
        } catch (IOException e) {
            throw exceptionFactory.apply(
                    "Failed to resolve real path for " + description,
                    e);
        }
    }

    private static void verifyRealPathContainment(
            Path baseDirectory,
            Path resolved,
            String key,
            String contextSuffix) {
        try {
            Path realBase = baseDirectory.toRealPath();
            if (Files.exists(resolved)) {
                Path realResolved = resolved.toRealPath();
                if (!realResolved.startsWith(realBase)) {
                    throw new RuleConfigException(
                            "Key '" + key + "' escapes bundle directory '" + baseDirectory
                                    + "' via symbolic link in " + contextSuffix);
                }
            } else if (Files.isSymbolicLink(resolved)) {
                Path parentReal = resolveNearestExistingAncestorRealPath(
                        baseDirectory, resolved.getParent(), realBase, key, contextSuffix);
                Path linkTarget = Files.readSymbolicLink(resolved);
                Path targetCandidate;
                if (linkTarget.isAbsolute()) {
                    targetCandidate = linkTarget.normalize();
                } else {
                    targetCandidate = parentReal.resolve(linkTarget).normalize();
                }
                if (!targetCandidate.startsWith(realBase)) {
                    throw new RuleConfigException(
                            "Key '" + key + "' escapes bundle directory '" + baseDirectory
                                    + "' via symbolic link in " + contextSuffix);
                }
            } else {
                resolveNearestExistingAncestorRealPath(
                        baseDirectory, resolved.getParent(), realBase, key, contextSuffix);
            }
        } catch (IOException e) {
            throw new RuleConfigException(
                    "Failed to verify real path containment for key '" + key + "' in "
                            + contextSuffix,
                    e);
        }
    }

    private static Path resolveNearestExistingAncestorRealPath(
            Path baseDirectory,
            Path startAncestor,
            Path realBase,
            String key,
            String contextSuffix) throws IOException {
        Path ancestor = startAncestor;
        while (ancestor != null && ancestor.startsWith(baseDirectory)) {
            if (Files.exists(ancestor)) {
                Path realAncestor = ancestor.toRealPath();
                if (!realAncestor.startsWith(realBase)) {
                    throw new RuleConfigException(
                            "Key '" + key + "' escapes bundle directory '" + baseDirectory
                                    + "' via symbolic link in " + contextSuffix);
                }
                return realAncestor;
            }
            if (ancestor.equals(baseDirectory)) {
                break;
            }
            ancestor = ancestor.getParent();
        }
        return realBase;
    }

    public static <E extends RuntimeException> String readUtf8File(
            Path file,
            String description,
            BiFunction<String, Throwable, E> exceptionFactory) {
        Path normalized = file.toAbsolutePath().normalize();
        if (!Files.exists(normalized) || !Files.isRegularFile(normalized)) {
            throw exceptionFactory.apply(
                    description + " does not exist or is not a regular file: " + normalized,
                    null);
        }
        try {
            byte[] bytes = Files.readAllBytes(normalized);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw exceptionFactory.apply("Failed to read " + description + ": " + normalized, e);
        }
    }
}