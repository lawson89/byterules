package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable descriptor of a rule's implementation source (Java handler class, inline JEXL
 * expression, or external JEXL script file).
 */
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

    /**
     * Creates a {@link HandlerSourceType#JAVA_FILE} handler source.
     *
     * @param rawValue relative path declared in the manifest
     * @param resolvedPath resolved contained path on disk (may be {@code null})
     * @return the handler source descriptor
     */
    public static HandlerSource javaFile(String rawValue, Path resolvedPath) {
        return new HandlerSource(HandlerSourceType.JAVA_FILE, rawValue, resolvedPath);
    }

    /**
     * Creates a {@link HandlerSourceType#JEXL_EXPR} handler source.
     *
     * @param expr inline JEXL expression text
     * @return the handler source descriptor
     */
    public static HandlerSource jexlExpr(String expr) {
        return new HandlerSource(HandlerSourceType.JEXL_EXPR, expr, null);
    }

    /**
     * Creates a {@link HandlerSourceType#JEXL_SCRIPT} handler source.
     *
     * @param rawValue relative script path declared in the manifest
     * @param resolvedPath resolved contained path on disk (may be {@code null})
     * @return the handler source descriptor
     */
    public static HandlerSource jexlScript(String rawValue, Path resolvedPath) {
        return new HandlerSource(HandlerSourceType.JEXL_SCRIPT, rawValue, resolvedPath);
    }

    /** Returns the handler source kind. */
    public HandlerSourceType getType() {
        return type;
    }

    /** Returns the raw path or expression text declared in the manifest. */
    public String getRawValue() {
        return rawValue;
    }

    /** Returns the resolved file path for file-backed handlers, or {@code null} for inline expressions. */
    public Path getResolvedPath() {
        return resolvedPath;
    }

    /** {@inheritDoc} */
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

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        return Objects.hash(type, rawValue, resolvedPath);
    }
}
