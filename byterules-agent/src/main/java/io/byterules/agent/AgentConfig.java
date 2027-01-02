package io.byterules.agent;

import io.byterules.agent.config.RuleFiles;
import io.byterules.agent.watch.ReloadTriggerWatcher;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable parsed configuration for {@link ByteRulesAgent}, populated from {@code premain} /
 * {@code agentmain} arguments and the {@value #BUNDLES_SYSTEM_PROPERTY} system property fallback.
 */
public final class AgentConfig {

    /** System property used as a fallback source for bundle paths when not specified in agent args. */
    public static final String BUNDLES_SYSTEM_PROPERTY = "byterules.bundles";

    /** Sentinel value indicating that loopback UDP audit streaming is disabled. */
    public static final int NO_AUDIT_UDP_PORT = 0;

    private final List<Path> bundlePaths;
    private final ReloadPolicy reloadPolicy;
    private final long pollMillis;
    private final int auditUdpPort;
    private final String auditAppName;
    private final AuditStderrMode auditStderrMode;

    private AgentConfig(
            List<Path> bundlePaths,
            ReloadPolicy reloadPolicy,
            long pollMillis,
            int auditUdpPort,
            String auditAppName,
            AuditStderrMode auditStderrMode) {
        this.bundlePaths = Collections.unmodifiableList(new ArrayList<>(bundlePaths));
        this.reloadPolicy = reloadPolicy;
        this.pollMillis = pollMillis;
        this.auditUdpPort = auditUdpPort;
        this.auditAppName = auditAppName;
        this.auditStderrMode = auditStderrMode;
    }

    /**
     * Parses agent arguments into an {@link AgentConfig}.
     *
     * <p>Accepts either a bare path/path-list or comma-separated {@code key=value} tokens
     * ({@code bundles}, {@code reload}, {@code pollMs}, {@code auditUdpPort}, {@code auditAppName},
     * {@code auditStderr}). Falls back to {@code -Dbyterules.bundles} when {@code bundles} is omitted.
     *
     * @param agentArgs raw argument string from {@code premain} or {@code agentmain} (may be {@code null})
     * @return the validated immutable configuration
     * @throws IllegalArgumentException if an argument is invalid, unknown, or no bundle path is configured
     */
    public static AgentConfig parse(String agentArgs) {
        List<String> rawBundlePaths = new ArrayList<>();
        ReloadPolicy reloadPolicy = ReloadPolicy.WATCH;
        long pollMs = ReloadTriggerWatcher.DEFAULT_POLL_MS;
        int auditUdpPort = NO_AUDIT_UDP_PORT;
        String auditAppName = null;
        AuditStderrMode auditStderrMode = AuditStderrMode.ASYNC;

        if (agentArgs != null && !agentArgs.trim().isEmpty()) {
            String trimmed = agentArgs.trim();
            if (!trimmed.contains("=")) {
                rawBundlePaths.addAll(RuleFiles.splitPathTokens(trimmed));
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

                    switch (key) {
                        case "bundles":
                            rawBundlePaths.addAll(RuleFiles.splitPathTokens(value));
                            break;
                        case "reload":
                            reloadPolicy = ReloadPolicy.parse(value);
                            break;
                        case "pollMs":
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
                            break;
                        case "auditUdpPort":
                            auditUdpPort = parseAuditUdpPort(value);
                            break;
                        case "auditAppName":
                            if (value.isEmpty()) {
                                throw new IllegalArgumentException("auditAppName must not be blank");
                            }
                            auditAppName = value;
                            break;
                        case "auditStderr":
                            auditStderrMode = AuditStderrMode.parse(value);
                            break;
                        default:
                            throw new IllegalArgumentException("Unknown agent argument key '" + key + "'");
                    }
                }
            }
        }

        if (rawBundlePaths.isEmpty()) {
            String propValue = System.getProperty(BUNDLES_SYSTEM_PROPERTY);
            if (propValue != null && !propValue.trim().isEmpty()) {
                rawBundlePaths.addAll(RuleFiles.splitPathTokens(propValue));
            }
        }
        if (rawBundlePaths.isEmpty()) {
            throw new IllegalArgumentException(
                    "Missing required bundle path(s) (pass bundles=/path/to/bundles or -D"
                    + BUNDLES_SYSTEM_PROPERTY + "=...)");
        }

        List<Path> rawPaths = new ArrayList<>();
        for (String rawPath : rawBundlePaths) {
            rawPaths.add(Paths.get(rawPath));
        }
        Set<Path> resolved = new LinkedHashSet<>(RuleFiles.normalizeBundlePaths(rawPaths));
        return new AgentConfig(
                new ArrayList<>(resolved),
                reloadPolicy,
                pollMs,
                auditUdpPort,
                auditAppName,
                auditStderrMode);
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

    /** Returns the normalized, deduplicated list of configured bundle directories or manifest files. */
    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    /** Returns the configured reload trigger policy. */
    public ReloadPolicy getReloadPolicy() {
        return reloadPolicy;
    }

    /** Returns the trigger-file polling interval in milliseconds. */
    public long getPollMillis() {
        return pollMillis;
    }

    /** Returns {@code true} if loopback UDP audit streaming is enabled. */
    public boolean isAuditUdpEnabled() {
        return auditUdpPort > NO_AUDIT_UDP_PORT;
    }

    /** Returns the target loopback UDP port, or {@link #NO_AUDIT_UDP_PORT} when disabled. */
    public int getAuditUdpPort() {
        return auditUdpPort;
    }

    /** Returns the explicit application name override for UDP audit events, or {@code null} if unset. */
    public String getAuditAppName() {
        return auditAppName;
    }

    /** Returns the configured {@code stderr} audit delivery mode. */
    public AuditStderrMode getAuditStderrMode() {
        return auditStderrMode;
    }
}