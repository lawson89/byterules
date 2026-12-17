package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.Objects;

public final class HandlerSource {

    private final HandlerSourceType type;
    private final String rawValue;
    private final Path resolvedPath;

    private HandlerSource(HandlerSourceType type, String rawValue, Path resolvedPath) {
        this.type = Objects.requireNonNull(type, "type must not be null");
        if (rawValue == null || rawValue.trim().isEmpty()) {
            throw new IllegalArgumentException("rawValue must not be blank");
        }
        this.rawValue = rawValue;
        this.resolvedPath = resolvedPath;
    }

    public static HandlerSource javaFile(String rawValue, Path resolvedPath) {
        return new HandlerSource(HandlerSourceType.JAVA_FILE, rawValue, resolvedPath);
    }

    public static HandlerSource jexlExpr(String expr) {
        return new HandlerSource(HandlerSourceType.JEXL_EXPR, expr, null);
    }

    public static HandlerSource jexlScript(String rawValue, Path resolvedPath) {
        return new HandlerSource(HandlerSourceType.JEXL_SCRIPT, rawValue, resolvedPath);
    }

    public HandlerSourceType getType() {
        return type;
    }

    public String getRawValue() {
        return rawValue;
    }

    public Path getResolvedPath() {
        return resolvedPath;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof HandlerSource)) {
            return false;
        }
        HandlerSource that = (HandlerSource) o;
        return type == that.type
                && Objects.equals(rawValue, that.rawValue)
                && Objects.equals(resolvedPath, that.resolvedPath);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, rawValue, resolvedPath);
    }
}
