package io.byterules.agent.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;

public final class RuleFiles {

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
