package io.byterules.agent;

import io.byterules.agent.watch.DebouncedWatchService;

import java.nio.file.Path;
import java.nio.file.Paths;

public final class AgentConfig {

    public static final String RULES_SYSTEM_PROPERTY = "byterules.rules";

    private final Path rulesFile;
    private final boolean watchEnabled;
    private final long debounceMillis;

    private AgentConfig(Path rulesFile, boolean watchEnabled, long debounceMillis) {
        this.rulesFile = rulesFile;
        this.watchEnabled = watchEnabled;
        this.debounceMillis = debounceMillis;
    }

    public static AgentConfig parse(String agentArgs) {
        String rulesPath = null;
        boolean watch = true;
        long debounceMs = DebouncedWatchService.DEFAULT_DEBOUNCE_MS;

        if (agentArgs != null && !agentArgs.trim().isEmpty()) {
            String trimmed = agentArgs.trim();
            if (!trimmed.contains("=")) {
                rulesPath = trimmed;
            } else {
                String[] parts = trimmed.split(",");
                for (String part : parts) {
                    String token = part.trim();
                    if (token.isEmpty()) {
                        continue;
                    }
                    int eq = token.indexOf('=');
                    if (eq <= 0) {
                        throw new IllegalArgumentException("Invalid agent argument '" + token + "'");
                    }
                    String key = token.substring(0, eq).trim();
                    String value = token.substring(eq + 1).trim();
                    if ("rules".equals(key)) {
                        rulesPath = value;
                    } else if ("watch".equals(key)) {
                        watch = Boolean.parseBoolean(value);
                    } else if ("debounceMs".equals(key)) {
                        try {
                            debounceMs = Long.parseLong(value);
                        } catch (NumberFormatException ex) {
                            throw new IllegalArgumentException(
                                    "Invalid debounceMs value '" + value + "'", ex);
                        }
                        if (debounceMs <= 0L) {
                            throw new IllegalArgumentException(
                                    "debounceMs must be positive, got: " + debounceMs);
                        }
                    } else {
                        throw new IllegalArgumentException("Unknown agent argument key '" + key + "'");
                    }
                }
            }
        }

        if (rulesPath == null || rulesPath.trim().isEmpty()) {
            rulesPath = System.getProperty(RULES_SYSTEM_PROPERTY);
        }
        if (rulesPath == null || rulesPath.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Missing required rules file path (pass rules=/path/to/rules.toml or -D"
                            + RULES_SYSTEM_PROPERTY + "=...)");
        }

        Path resolved = Paths.get(rulesPath.trim()).toAbsolutePath().normalize();
        return new AgentConfig(resolved, watch, debounceMs);
    }

    public Path getRulesFile() {
        return rulesFile;
    }

    public boolean isWatchEnabled() {
        return watchEnabled;
    }

    public long getDebounceMillis() {
        return debounceMillis;
    }
}
