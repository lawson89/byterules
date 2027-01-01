package io.byterules.demo.service;

import java.util.Objects;

/**
 * Immutable result returned by demo services and rendered on the dashboard.
 */
public final class ServiceOutcome {

    /** Execution outcome status displayed in the UI. */
    public enum Status {
        /** Call completed normally. */
        ALLOWED,
        /** Call was blocked by a ByteRules security rule. */
        BLOCKED,
        /** Call failed with a regular error. */
        ERROR,
        /** Call hit an injected test-mode fault. */
        FAULT
    }

    private final Status status;
    private final String title;
    private final String detail;
    private final String output;

    /**
     * Creates a service outcome.
     *
     * @param status outcome status
     * @param title short summary heading
     * @param detail optional detail explanation
     * @param output optional command/query output payload
     */
    public ServiceOutcome(Status status, String title, String detail, String output) {
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.title = Objects.requireNonNull(title, "title must not be null");
        if (detail == null) {
            this.detail = "";
        } else {
            this.detail = detail;
        }
        if (output == null) {
            this.output = "";
        } else {
            this.output = output;
        }
    }

    /** Returns the outcome status. */
    public Status getStatus() {
        return status;
    }

    /** Returns the short summary title. */
    public String getTitle() {
        return title;
    }

    /** Returns the detail explanation string. */
    public String getDetail() {
        return detail;
    }

    /** Returns the captured output payload string. */
    public String getOutput() {
        return output;
    }
}
