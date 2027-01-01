package io.byterules.studio.authoring;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Structured diagnostic produced from bundle validation or rule compilation failures.
 */
public final class ValidationDiagnostic {

    /** Diagnostic severity level. */
    public enum Severity {
        /** Validation or compilation error preventing activation. */
        ERROR,
        /** Non-fatal warning. */
        WARNING
    }

    private final Severity severity;
    private final Path filePath;
    private final int line;
    private final int column;
    private final String message;

    /**
     * Creates a structured diagnostic with 1-based line and column clamping.
     *
     * @param severity severity level (defaults to {@link Severity#ERROR} when {@code null})
     * @param filePath associated source or manifest file (may be {@code null})
     * @param line 1-based line number (values below 1 clamp to 1)
     * @param column 1-based column number (values below 1 clamp to 1)
     * @param message diagnostic message
     */
    public ValidationDiagnostic(Severity severity, Path filePath, int line, int column, String message) {
        if (severity == null) {
            this.severity = Severity.ERROR;
        } else {
            this.severity = severity;
        }
        this.filePath = filePath;
        if (line < 1) {
            this.line = 1;
        } else {
            this.line = line;
        }
        if (column < 1) {
            this.column = 1;
        } else {
            this.column = column;
        }
        if (message == null) {
            this.message = "";
        } else {
            this.message = message;
        }
    }

    /** Returns the diagnostic severity level. */
    public Severity getSeverity() {
        return severity;
    }

    /** Returns the associated file path, or {@code null} if unknown. */
    public Path getFilePath() {
        return filePath;
    }

    /** Returns the 1-based line number. */
    public int getLine() {
        return line;
    }

    /** Returns the 1-based column number. */
    public int getColumn() {
        return column;
    }

    /** Returns the diagnostic message. */
    public String getMessage() {
        return message;
    }

    /** {@inheritDoc} */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ValidationDiagnostic)) {
            return false;
        }
        ValidationDiagnostic that = (ValidationDiagnostic) o;
        return line == that.line
                && column == that.column
                && severity == that.severity
                && Objects.equals(filePath, that.filePath)
                && Objects.equals(message, that.message);
    }

    /** {@inheritDoc} */
    @Override
    public int hashCode() {
        return Objects.hash(severity, filePath, line, column, message);
    }
}
