package io.byterules.agent;

import io.byterules.agent.watch.DebouncedWatchService;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class AgentConfig {

    public static final String BUNDLES_SYSTEM_PROPERTY = "byterules.bundles";

    private final List<Path> bundlePaths;
    private final boolean watchEnabled;
    private final long debounceMillis;

    private AgentConfig(List<Path> bundlePaths, boolean watchEnabled, long debounceMillis) {
        this.bundlePaths = Collections.unmodifiableList(new ArrayList<>(bundlePaths));
        this.watchEnabled = watchEnabled;
        this.debounceMillis = debounceMillis;
    }

    public static AgentConfig parse(String agentArgs) {
        List<String> rawBundlePaths = new ArrayList<>();
        boolean watch = true;
        long debounceMs = DebouncedWatchService.DEFAULT_DEBOUNCE_MS;

        if (agentArgs != null && !agentArgs.trim().isEmpty()) {
            String trimmed = agentArgs.trim();
            if (!trimmed.contains("=")) {
                addSplitPaths(trimmed, rawBundlePaths);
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
                    if ("bundles".equals(key)) {
                        addSplitPaths(value, rawBundlePaths);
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

        if (rawBundlePaths.isEmpty()) {
            String propValue = System.getProperty(BUNDLES_SYSTEM_PROPERTY);
            if (propValue != null && !propValue.trim().isEmpty()) {
                addSplitPaths(propValue, rawBundlePaths);
            }
        }
        if (rawBundlePaths.isEmpty()) {
            throw new IllegalArgumentException(
                    "Missing required bundle path(s) (pass bundles=/path/to/bundles or -D"
                            + BUNDLES_SYSTEM_PROPERTY + "=...)");
        }

        Set<Path> resolved = new LinkedHashSet<>();
        for (String rawPath : rawBundlePaths) {
            resolved.add(Paths.get(rawPath).toAbsolutePath().normalize());
        }
        return new AgentConfig(new ArrayList<>(resolved), watch, debounceMs);
    }

    private static void addSplitPaths(String rawValue, List<String> target) {
        String[] segments = rawValue.split(Pattern.quote(File.pathSeparator));
        for (String segment : segments) {
            String trimmed = segment.trim();
            if (!trimmed.isEmpty()) {
                target.add(trimmed);
            }
        }
    }

    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    public boolean isWatchEnabled() {
        return watchEnabled;
    }

    public long getDebounceMillis() {
        return debounceMillis;
    }
}