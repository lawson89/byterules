package io.byterules.agent.config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
