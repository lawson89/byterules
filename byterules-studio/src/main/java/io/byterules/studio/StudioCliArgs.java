package io.byterules.studio;

import io.byterules.agent.config.RuleFiles;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable CLI argument parser for {@link ByteRulesStudioApp}.
 */
public final class StudioCliArgs {

    /** Default loopback UDP port listened to by Studio. */
    public static final int DEFAULT_UDP_PORT = 41234;

    /** Minimum valid UDP port number. */
    public static final int MIN_UDP_PORT = 1;

    /** Maximum valid UDP port number. */
    public static final int MAX_UDP_PORT = 65535;

    private final List<Path> bundlePaths;
    private final int udpPort;
    private final boolean portExplicit;
    private final boolean helpRequested;
    private final String errorMessage;

    private StudioCliArgs(
            List<Path> bundlePaths,
            int udpPort,
            boolean portExplicit,
            boolean helpRequested,
            String errorMessage) {
        this.bundlePaths = Collections.unmodifiableList(new ArrayList<>(bundlePaths));
        this.udpPort = udpPort;
        this.portExplicit = portExplicit;
        this.helpRequested = helpRequested;
        this.errorMessage = errorMessage;
    }

    /**
     * Parses command-line arguments ({@code --bundles}, {@code --port}, {@code -h}/{@code --help}).
     *
     * @param args raw command-line arguments (may be {@code null})
     * @return immutable parsed result containing either validated options or an error message
     */
    public static StudioCliArgs parse(String[] args) {
        List<Path> bundlePaths = new ArrayList<>();
        int udpPort = DEFAULT_UDP_PORT;
        boolean portExplicit = false;
        boolean helpRequested = false;

        if (args == null) {
            return new StudioCliArgs(bundlePaths, udpPort, false, false, null);
        }

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg == null) {
                continue;
            }
            if ("-h".equals(arg) || "--help".equals(arg)) {
                helpRequested = true;
            } else if ("--bundles".equals(arg)) {
                if (i + 1 >= args.length) {
                    return error(bundlePaths, udpPort, portExplicit, "Missing value for --bundles");
                }
                i++;
                addSplitPaths(args[i], bundlePaths);
            } else if (arg.startsWith("--bundles=")) {
                String rawValue = arg.substring("--bundles=".length());
                if (rawValue.trim().isEmpty()) {
                    return error(bundlePaths, udpPort, portExplicit, "Missing value for --bundles=");
                }
                addSplitPaths(rawValue, bundlePaths);
            } else if ("--port".equals(arg)) {
                if (i + 1 >= args.length) {
                    return error(bundlePaths, udpPort, portExplicit, "Missing value for --port");
                }
                i++;
                int parsed = parseUdpPort(args[i]);
                if (parsed < 0) {
                    return error(
                            bundlePaths,
                            udpPort,
                            portExplicit,
                            "Invalid UDP port '" + args[i] + "' (expected 1..65535)");
                }
                udpPort = parsed;
                portExplicit = true;
            } else if (arg.startsWith("--port=")) {
                String rawValue = arg.substring("--port=".length());
                int parsed = parseUdpPort(rawValue);
                if (parsed < 0) {
                    return error(
                            bundlePaths,
                            udpPort,
                            portExplicit,
                            "Invalid UDP port '" + rawValue + "' (expected 1..65535)");
                }
                udpPort = parsed;
                portExplicit = true;
            } else {
                return error(bundlePaths, udpPort, portExplicit, "Unknown argument: " + arg);
            }
        }

        return new StudioCliArgs(bundlePaths, udpPort, portExplicit, helpRequested, null);
    }

    private static StudioCliArgs error(
            List<Path> bundlePaths,
            int udpPort,
            boolean portExplicit,
            String message) {
        return new StudioCliArgs(bundlePaths, udpPort, portExplicit, false, message);
    }

    /**
     * Returns whether the given integer is a valid UDP port ({@value #MIN_UDP_PORT}..{@value #MAX_UDP_PORT}).
     *
     * @param port candidate UDP port number
     * @return {@code true} if {@code port} is within the valid UDP port range
     */
    public static boolean isValidUdpPort(int port) {
        return port >= MIN_UDP_PORT && port <= MAX_UDP_PORT;
    }

    /**
     * Parses a UDP port string in the range {@value #MIN_UDP_PORT}..{@value #MAX_UDP_PORT}.
     *
     * @param rawValue raw text input (may be {@code null} or surrounded by whitespace)
     * @return the parsed port number, or {@code -1} if null, blank, non-numeric, or out of range
     */
    public static int parseUdpPort(String rawValue) {
        if (rawValue == null) {
            return -1;
        }
        String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            return -1;
        }
        try {
            int parsed = Integer.parseInt(trimmed);
            if (!isValidUdpPort(parsed)) {
                return -1;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    static void addSplitPaths(String rawValue, List<Path> target) {
        List<String> tokens = new ArrayList<>();
        addSplitPaths(rawValue, File.pathSeparatorChar, tokens);
        for (String token : tokens) {
            target.add(Paths.get(token));
        }
    }

    static void addSplitPaths(String rawValue, char pathSeparatorChar, List<String> targetTokens) {
        if (rawValue == null || rawValue.trim().isEmpty()) {
            return;
        }
        String[] commaParts = rawValue.split(",", -1);
        for (String commaPart : commaParts) {
            targetTokens.addAll(RuleFiles.splitPathTokens(commaPart, pathSeparatorChar));
        }
    }

    /** Returns the formatted CLI usage/help text. */
    public static String usageText() {
        return "Usage: java -jar byterules-studio.jar [options]\n"
                + "Options:\n"
                + "  --bundles <path1,path2>   Bundle directory or manifest path(s) (repeatable)\n"
                + "  --port <1..65535>         Loopback UDP audit port (default: " + DEFAULT_UDP_PORT + ")\n"
                + "  -h, --help                Show this help message\n";
    }

    /** Returns the unmodifiable list of bundle paths passed via {@code --bundles}. */
    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    /** Returns the configured or default loopback UDP port. */
    public int getUdpPort() {
        return udpPort;
    }

    /** Returns {@code true} if {@code --port} was explicitly supplied on the command line. */
    public boolean isPortExplicit() {
        return portExplicit;
    }

    /** Returns {@code true} if {@code -h} or {@code --help} was requested. */
    public boolean isHelpRequested() {
        return helpRequested;
    }

    /** Returns the parse error message, or {@code null} if parsing succeeded. */
    public String getErrorMessage() {
        return errorMessage;
    }
}
