package io.byterules.studio.authoring;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Structured diagnostic produced from bundle validation or rule compilation failures.
 */
public final class ValidationDiagnostic {

    public enum Severity {
        ERROR,
        WARNING
    }

    private final Severity severity;
    private final Path filePath;
    private final int line;
    private final int column;
    private final String message;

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

    public Severity getSeverity() {
        return severity;
    }

    public Path getFilePath() {
        return filePath;
    }

    public int getLine() {
        return line;
    }

    public int getColumn() {
        return column;
    }

    public String getMessage() {
        return message;
    }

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

    @Override
    public int hashCode() {
        return Objects.hash(severity, filePath, line, column, message);
    }
}
