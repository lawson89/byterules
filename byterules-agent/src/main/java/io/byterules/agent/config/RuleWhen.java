package io.byterules.agent.config;

public enum RuleWhen {
    ENTRY,
    EXIT,
    BOTH;

    public boolean isEntry() {
        return this == ENTRY || this == BOTH;
    }

    public boolean isExit() {
        return this == EXIT || this == BOTH;
    }
}
