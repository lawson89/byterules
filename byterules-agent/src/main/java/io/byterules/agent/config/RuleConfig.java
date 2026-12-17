package io.byterules.agent.config;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class RuleConfig {

    private final Path baseDirectory;
    private final List<RuleDefinition> rules;
    private final boolean testModeEnabled;

    public RuleConfig(Path baseDirectory, List<RuleDefinition> rules, boolean testModeEnabled) {
        this.baseDirectory = baseDirectory;
        if (rules == null) {
            this.rules = Collections.emptyList();
        } else {
            this.rules = Collections.unmodifiableList(new ArrayList<>(rules));
        }
        this.testModeEnabled = testModeEnabled;
    }

    public Path getBaseDirectory() {
        return baseDirectory;
    }

    public List<RuleDefinition> getRules() {
        return rules;
    }

    public boolean isTestModeEnabled() {
        return testModeEnabled;
    }

    public boolean isEmpty() {
        return rules.isEmpty();
    }
}
