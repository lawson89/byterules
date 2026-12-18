package io.byterules.demo.service;

import java.util.Objects;

public final class ServiceOutcome {

    public enum Status {
        ALLOWED,
        BLOCKED,
        ERROR,
        FAULT
    }

    private final Status status;
    private final String title;
    private final String detail;
    private final String output;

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

    public Status getStatus() {
        return status;
    }

    public String getTitle() {
        return title;
    }

    public String getDetail() {
        return detail;
    }

    public String getOutput() {
        return output;
    }
}
