package io.byterules.agent;

import io.byterules.agent.watch.ReloadTriggerWatcher;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class AgentConfig {

    public static final String BUNDLES_SYSTEM_PROPERTY = "byterules.bundles";
    public static final int NO_AUDIT_UDP_PORT = 0;

    private final List<Path> bundlePaths;
    private final ReloadPolicy reloadPolicy;
    private final boolean reloadPolicyExplicit;
    private final long pollMillis;
    private final boolean pollMillisExplicit;
    private final int auditUdpPort;
    private final boolean auditUdpPortExplicit;
    private final String auditAppName;
    private final boolean auditAppNameExplicit;

    private AgentConfig(
            List<Path> bundlePaths,
            ReloadPolicy reloadPolicy,
            boolean reloadPolicyExplicit,
            long pollMillis,
            boolean pollMillisExplicit,
            int auditUdpPort,
            boolean auditUdpPortExplicit,
            String auditAppName,
            boolean auditAppNameExplicit) {
        this.bundlePaths = Collections.unmodifiableList(new ArrayList<>(bundlePaths));
        this.reloadPolicy = reloadPolicy;
        this.reloadPolicyExplicit = reloadPolicyExplicit;
        this.pollMillis = pollMillis;
        this.pollMillisExplicit = pollMillisExplicit;
        this.auditUdpPort = auditUdpPort;
        this.auditUdpPortExplicit = auditUdpPortExplicit;
        this.auditAppName = auditAppName;
        this.auditAppNameExplicit = auditAppNameExplicit;
    }

    public static AgentConfig parse(String agentArgs) {
        List<String> rawBundlePaths = new ArrayList<>();
        ReloadPolicy reloadPolicy = ReloadPolicy.WATCH;
        boolean reloadPolicyExplicit = false;
        boolean reloadSpecified = false;
        boolean watchSpecified = false;
        boolean watchValue = true;
        long pollMs = ReloadTriggerWatcher.DEFAULT_POLL_MS;
        boolean pollMillisExplicit = false;
        int auditUdpPort = NO_AUDIT_UDP_PORT;
        boolean auditUdpPortExplicit = false;
        String auditAppName = null;
        boolean auditAppNameExplicit = false;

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
                    } else if ("reload".equals(key)) {
                        reloadPolicy = ReloadPolicy.parse(value);
                        reloadSpecified = true;
                        reloadPolicyExplicit = true;
                    } else if ("watch".equals(key)) {
                        watchValue = parseStrictBoolean("watch", value);
                        watchSpecified = true;
                        reloadPolicyExplicit = true;
                    } else if ("pollMs".equals(key)) {
                        try {
                            pollMs = Long.parseLong(value);
                        } catch (NumberFormatException ex) {
                            throw new IllegalArgumentException(
                                    "Invalid pollMs value '" + value + "'", ex);
                        }
                        if (pollMs <= 0L) {
                            throw new IllegalArgumentException(
                                    "pollMs must be positive, got: " + pollMs);
                        }
                        pollMillisExplicit = true;
                    } else if ("auditUdpPort".equals(key)) {
                        auditUdpPort = parseAuditUdpPort(value);
                        auditUdpPortExplicit = true;
                    } else if ("auditAppName".equals(key)) {
                        if (value.isEmpty()) {
                            throw new IllegalArgumentException("auditAppName must not be blank");
                        }
                        auditAppName = value;
                        auditAppNameExplicit = true;
                    } else {
                        throw new IllegalArgumentException("Unknown agent argument key '" + key + "'");
                    }
                }
            }
        }

        if (reloadSpecified && watchSpecified) {
            throw new IllegalArgumentException(
                    "Cannot specify both 'reload' and 'watch' agent arguments; use 'reload=watch|manual|none'");
        }
        if (watchSpecified) {
            if (watchValue) {
                reloadPolicy = ReloadPolicy.WATCH;
            } else {
                reloadPolicy = ReloadPolicy.MANUAL;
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
        return new AgentConfig(
                new ArrayList<>(resolved),
                reloadPolicy,
                reloadPolicyExplicit,
                pollMs,
                pollMillisExplicit,
                auditUdpPort,
                auditUdpPortExplicit,
                auditAppName,
                auditAppNameExplicit);
    }

    private static int parseAuditUdpPort(String rawValue) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Invalid auditUdpPort value '" + rawValue + "' (expected 1..65535, off, or none)");
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        if ("off".equals(normalized) || "none".equals(normalized)) {
            return NO_AUDIT_UDP_PORT;
        }
        int parsed;
        try {
            parsed = Integer.parseInt(rawValue.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "Invalid auditUdpPort value '" + rawValue + "' (expected 1..65535, off, or none)", ex);
        }
        if (parsed < 1 || parsed > 65535) {
            throw new IllegalArgumentException(
                    "auditUdpPort must be between 1 and 65535, got: " + parsed);
        }
        return parsed;
    }

    private static boolean parseStrictBoolean(String key, String rawValue) {
        if (rawValue != null) {
            String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
            if ("true".equals(normalized)) {
                return true;
            }
            if ("false".equals(normalized)) {
                return false;
            }
        }
        throw new IllegalArgumentException(
                "Invalid " + key + " value '" + rawValue + "' (expected true or false)");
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

    public ReloadPolicy getReloadPolicy() {
        return reloadPolicy;
    }

    public boolean isWatchEnabled() {
        return reloadPolicy == ReloadPolicy.WATCH;
    }

    public long getPollMillis() {
        return pollMillis;
    }

    boolean isPollMillisExplicit() {
        return pollMillisExplicit;
    }

    public boolean isAuditUdpEnabled() {
        return auditUdpPort > NO_AUDIT_UDP_PORT;
    }

    public int getAuditUdpPort() {
        return auditUdpPort;
    }

    public String getAuditAppName() {
        return auditAppName;
    }

    boolean isReloadPolicyExplicit() {
        return reloadPolicyExplicit;
    }

    boolean isAuditUdpPortExplicit() {
        return auditUdpPortExplicit;
    }

    boolean isAuditAppNameExplicit() {
        return auditAppNameExplicit;
    }
}
