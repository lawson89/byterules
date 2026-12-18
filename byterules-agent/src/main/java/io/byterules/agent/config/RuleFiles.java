package io.byterules.agent.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiFunction;

public final class RuleFiles {

    private RuleFiles() {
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
