package io.byterules.agent;

import java.util.Locale;

/**
 * Controls how the ByteRules agent delivers audit output to {@link System#err} when no custom
 * host primary {@code AuditSink} is installed.
 */
public enum AuditStderrMode {
    /** Enqueue raw audit events and write them in batches on a single background daemon thread. */
    ASYNC,
    /** Keep the bootstrap synchronous {@code System.err::println} fallback sink on caller threads. */
    SYNC,
    /** Suppress {@code stderr} audit output using a quiet no-op primary sink. */
    OFF;

    /**
     * Parses a case-insensitive {@code auditStderr} mode string ({@code async}, {@code sync},
     * {@code off}, or {@code none}).
     *
     * @param rawValue the raw mode string
     * @return the matching {@link AuditStderrMode}
     * @throws IllegalArgumentException if {@code rawValue} is {@code null}, blank, or unrecognized
     */
    public static AuditStderrMode parse(String rawValue) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Invalid auditStderr value '" + rawValue + "' (expected async, sync, off, or none)");
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        if ("async".equals(normalized)) {
            return ASYNC;
        }
        if ("sync".equals(normalized)) {
            return SYNC;
        }
        if ("off".equals(normalized) || "none".equals(normalized)) {
            return OFF;
        }
        throw new IllegalArgumentException(
                "Invalid auditStderr value '" + rawValue + "' (expected async, sync, off, or none)");
    }
}
