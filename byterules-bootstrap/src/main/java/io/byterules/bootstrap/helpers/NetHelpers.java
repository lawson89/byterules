package io.byterules.bootstrap.helpers;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.util.Locale;

/**
 * Stateless, DNS-free network and URL inspection helpers shared between JEXL rules ({@code net.*})
 * and Java handlers.
 */
public final class NetHelpers {

    public static final NetHelpers INSTANCE = new NetHelpers();

    private NetHelpers() {
    }

    public static String host(Object target) {
        if (target == null) {
            return "";
        }
        if (target instanceof URL) {
            return nonNull(((URL) target).getHost());
        }
        if (target instanceof URI) {
            return nonNull(((URI) target).getHost());
        }
        if (target instanceof InetSocketAddress) {
            return nonNull(((InetSocketAddress) target).getHostString());
        }
        if (target instanceof Socket) {
            InetAddress addr = ((Socket) target).getInetAddress();
            if (addr != null) {
                return nonNull(addr.getHostAddress());
            }
            return "";
        }
        if (target instanceof InetAddress) {
            return nonNull(((InetAddress) target).getHostAddress());
        }
        String raw = String.valueOf(target).trim();
        if (raw.isEmpty()) {
            return "";
        }
        if (raw.contains("://")) {
            try {
                URI uri = URI.create(raw);
                if (uri.getHost() != null) {
                    return stripBrackets(uri.getHost());
                }
            } catch (IllegalArgumentException ignored) {
                // Fall through to manual parsing
            }
        }
        if (raw.startsWith("[")) {
            int close = raw.indexOf(']');
            if (close > 1) {
                return raw.substring(1, close);
            }
        }
        int colon = raw.indexOf(':');
        if (colon > 0 && raw.indexOf(':', colon + 1) < 0) {
            return raw.substring(0, colon);
        }
        return stripBrackets(raw);
    }

    public static int port(Object target) {
        if (target == null) {
            return -1;
        }
        if (target instanceof URL) {
            return ((URL) target).getPort();
        }
        if (target instanceof URI) {
            return ((URI) target).getPort();
        }
        if (target instanceof InetSocketAddress) {
            return ((InetSocketAddress) target).getPort();
        }
        if (target instanceof Socket) {
            return ((Socket) target).getPort();
        }
        String raw = String.valueOf(target).trim();
        if (raw.isEmpty()) {
            return -1;
        }
        if (raw.contains("://")) {
            try {
                return URI.create(raw).getPort();
            } catch (IllegalArgumentException ignored) {
                return -1;
            }
        }
        int colon = raw.lastIndexOf(':');
        if (colon > 0 && colon < raw.length() - 1) {
            try {
                return Integer.parseInt(raw.substring(colon + 1));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    public static boolean isLoopbackOrPrivate(String host) {
        if (host == null) {
            return false;
        }
        String normalized = stripZoneId(stripBrackets(host.trim())).toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return false;
        }
        if ("localhost".equals(normalized)
                || "localhost.".equals(normalized)
                || "ip6-localhost".equals(normalized)) {
            return true;
        }
        int[] ipv4 = parseIpv4(normalized);
        if (ipv4 != null) {
            return isPrivateOrLoopbackIpv4(ipv4);
        }
        if (normalized.startsWith("::ffff:")) {
            int[] mapped = parseIpv4(normalized.substring("::ffff:".length()));
            if (mapped != null) {
                return isPrivateOrLoopbackIpv4(mapped);
            }
        }
        if ("::1".equals(normalized) || "::".equals(normalized) || "0:0:0:0:0:0:0:1".equals(normalized)) {
            return true;
        }
        if (normalized.startsWith("fe80:") || normalized.startsWith("fe90:")
                || normalized.startsWith("fea0:") || normalized.startsWith("feb0:")) {
            return true;
        }
        return isIpv6UniqueLocal(normalized);
    }

    public static boolean isCloudMetadataIp(String host) {
        if (host == null) {
            return false;
        }
        String normalized = stripZoneId(stripBrackets(host.trim())).toLowerCase(Locale.ROOT);
        return "169.254.169.254".equals(normalized)
                || "169.254.170.2".equals(normalized)
                || "100.100.100.200".equals(normalized)
                || "fd00:ec2::254".equals(normalized)
                || "metadata.google.internal".equals(normalized);
    }

    public static boolean isScheme(Object target, String... schemes) {
        if (target == null || schemes == null || schemes.length == 0) {
            return false;
        }
        String actual = extractScheme(target);
        if (actual == null || actual.isEmpty()) {
            return false;
        }
        String lowerActual = actual.toLowerCase(Locale.ROOT);
        for (String scheme : schemes) {
            if (scheme != null && lowerActual.equals(scheme.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static String extractScheme(Object target) {
        if (target instanceof URL) {
            return ((URL) target).getProtocol();
        }
        if (target instanceof URI) {
            return ((URI) target).getScheme();
        }
        String raw = String.valueOf(target).trim();
        int idx = raw.indexOf(':');
        if (idx <= 0) {
            return null;
        }
        return raw.substring(0, idx);
    }

    private static int[] parseIpv4(String text) {
        String[] parts = text.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            if (parts[i].isEmpty()) {
                return null;
            }
            try {
                int val = Integer.parseInt(parts[i]);
                if (val < 0 || val > 255) {
                    return null;
                }
                octets[i] = val;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return octets;
    }

    private static boolean isPrivateOrLoopbackIpv4(int[] o) {
        if (o[0] == 127 || o[0] == 10 || o[0] == 0) {
            return true;
        }
        if (o[0] == 172 && o[1] >= 16 && o[1] <= 31) {
            return true;
        }
        if (o[0] == 192 && o[1] == 168) {
            return true;
        }
        if (o[0] == 169 && o[1] == 254) {
            return true;
        }
        return o[0] == 100 && o[1] >= 64 && o[1] <= 127;
    }

    private static String stripBrackets(String host) {
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    private static String stripZoneId(String host) {
        int pct = host.indexOf('%');
        if (pct > 0) {
            return host.substring(0, pct);
        }
        return host;
    }

    private static boolean isIpv6UniqueLocal(String normalized) {
        if (!normalized.startsWith("fc") && !normalized.startsWith("fd")) {
            return false;
        }
        int colon = normalized.indexOf(':');
        if (colon != 4 || normalized.indexOf(':', colon + 1) <= colon) {
            return false;
        }
        return isHexDigit(normalized.charAt(2)) && isHexDigit(normalized.charAt(3));
    }

    private static boolean isHexDigit(char ch) {
        return (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F');
    }

    private static String nonNull(String value) {
        if (value == null) {
            return "";
        }
        return value;
    }
}
