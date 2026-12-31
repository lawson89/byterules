package io.byterules.studio;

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

    public static final int DEFAULT_UDP_PORT = 41234;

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
                Integer parsed = parsePort(args[i]);
                if (parsed == null) {
                    return error(
                            bundlePaths,
                            udpPort,
                            portExplicit,
                            "Invalid UDP port '" + args[i] + "' (expected 1..65535)");
                }
                udpPort = parsed.intValue();
                portExplicit = true;
            } else if (arg.startsWith("--port=")) {
                String rawValue = arg.substring("--port=".length());
                Integer parsed = parsePort(rawValue);
                if (parsed == null) {
                    return error(
                            bundlePaths,
                            udpPort,
                            portExplicit,
                            "Invalid UDP port '" + rawValue + "' (expected 1..65535)");
                }
                udpPort = parsed.intValue();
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

    private static Integer parsePort(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String trimmed = rawValue.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(trimmed);
            if (parsed < 1 || parsed > 65535) {
                return null;
            }
            return Integer.valueOf(parsed);
        } catch (NumberFormatException ex) {
            return null;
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
        String[] commaParts = rawValue.split(",");
        for (String commaPart : commaParts) {
            String trimmedComma = commaPart.trim();
            if (trimmedComma.isEmpty()) {
                continue;
            }
            if (pathSeparatorChar == ';') {
                String[] semiParts = trimmedComma.split(";");
                for (String part : semiParts) {
                    addIfNonBlank(part, targetTokens);
                }
            } else {
                String[] colonParts = trimmedComma.split(":");
                for (String part : colonParts) {
                    addIfNonBlank(part, targetTokens);
                }
            }
        }
    }

    private static void addIfNonBlank(String rawPath, List<String> targetTokens) {
        if (rawPath == null) {
            return;
        }
        String trimmed = rawPath.trim();
        if (!trimmed.isEmpty()) {
            targetTokens.add(trimmed);
        }
    }

    public static String usageText() {
        return "Usage: java -jar byterules-studio.jar [options]\n"
                + "Options:\n"
                + "  --bundles <path1,path2>   Bundle directory or manifest path(s) (repeatable)\n"
                + "  --port <1..65535>         Loopback UDP audit port (default: " + DEFAULT_UDP_PORT + ")\n"
                + "  -h, --help                Show this help message\n";
    }

    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    public int getUdpPort() {
        return udpPort;
    }

    public boolean isPortExplicit() {
        return portExplicit;
    }

    public boolean isHelpRequested() {
        return helpRequested;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
