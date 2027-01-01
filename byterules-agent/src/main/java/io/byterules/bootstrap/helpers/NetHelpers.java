package io.byterules.bootstrap.helpers;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.util.Arrays;
import java.util.Locale;

/**
 * Stateless, DNS-free network and URL inspection helpers shared between JEXL rules ({@code net.*})
 * and Java handlers.
 */
public final class NetHelpers {

    /** Singleton instance exposed to JEXL rules as {@code net}. */
    public static final NetHelpers INSTANCE = new NetHelpers();

    private static final byte[] AWS_IPV6_METADATA_BYTES = new byte[]{
            (byte) 0xfd, 0x00, 0x0e, (byte) 0xc2,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x02, 0x54
    };

    private NetHelpers() {
    }

    /**
     * Extracts the host name or literal IP address from a {@link URL}, {@link URI},
     * {@link InetSocketAddress}, {@link Socket}, {@link InetAddress}, or string without performing
     * DNS resolution.
     *
     * @param target the network target or string (may be {@code null})
     * @return the host string with surrounding IPv6 brackets removed, or an empty string if absent
     */
    public static String host(Object target) {
        if (target == null) {
            return "";
        }
        if (target instanceof URL) {
            return stripBrackets(nonNull(((URL) target).getHost()));
        }
        if (target instanceof URI) {
            return stripBrackets(nonNull(((URI) target).getHost()));
        }
        if (target instanceof InetSocketAddress) {
            return stripBrackets(nonNull(((InetSocketAddress) target).getHostString()));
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

    /**
     * Extracts the numeric port from a {@link URL}, {@link URI}, {@link InetSocketAddress},
     * {@link Socket}, or string without performing DNS resolution.
     *
     * @param target the network target or string (may be {@code null})
     * @return the port number ({@code 0..65535}), or {@code -1} if absent or invalid
     */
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
        if (raw.startsWith("[")) {
            int close = raw.indexOf(']');
            if (close > 1 && close + 2 < raw.length() && raw.charAt(close + 1) == ':') {
                return parsePortNumber(raw.substring(close + 2));
            }
            return -1;
        }
        int firstColon = raw.indexOf(':');
        if (firstColon > 0 && firstColon < raw.length() - 1 && raw.indexOf(':', firstColon + 1) < 0) {
            return parsePortNumber(raw.substring(firstColon + 1));
        }
        return -1;
    }

    /**
     * Returns {@code true} if the literal host represents a loopback, unspecified, link-local,
     * carrier-grade NAT, or RFC 1918 / ULA private address.
     *
     * <p>Performs literal IPv4, IPv6, and IPv4-mapped IPv6 parsing only; never performs DNS lookups.
     *
     * @param host the host name or literal IP address (may be {@code null})
     * @return {@code true} if {@code host} matches a loopback or private address
     */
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
        byte[] ipv6 = parseIpv6(normalized);
        if (ipv6 != null) {
            int[] mappedIpv4 = extractIpv4Mapped(ipv6);
            if (mappedIpv4 != null) {
                return isPrivateOrLoopbackIpv4(mappedIpv4);
            }
            return isIpv6LoopbackOrUnspecified(ipv6)
                    || isIpv6LinkLocal(ipv6)
                    || isIpv6UniqueLocal(ipv6);
        }
        return false;
    }

    /**
     * Returns {@code true} if the literal host matches a known cloud instance metadata endpoint
     * ({@code 169.254.169.254}, {@code 169.254.170.2}, {@code 100.100.100.200},
     * {@code fd00:ec2::254}, IPv4-mapped equivalents, or {@code metadata.google.internal}).
     *
     * @param host the host name or literal IP address (may be {@code null})
     * @return {@code true} if {@code host} is a known cloud metadata address
     */
    public static boolean isCloudMetadataIp(String host) {
        if (host == null) {
            return false;
        }
        String normalized = stripZoneId(stripBrackets(host.trim())).toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return false;
        }
        if ("metadata.google.internal".equals(normalized)
                || "metadata.google.internal.".equals(normalized)) {
            return true;
        }
        int[] ipv4 = parseIpv4(normalized);
        if (ipv4 != null) {
            return isCloudMetadataIpv4(ipv4);
        }
        byte[] ipv6 = parseIpv6(normalized);
        if (ipv6 != null) {
            int[] mappedIpv4 = extractIpv4Mapped(ipv6);
            if (mappedIpv4 != null) {
                return isCloudMetadataIpv4(mappedIpv4);
            }
            return Arrays.equals(AWS_IPV6_METADATA_BYTES, ipv6);
        }
        return false;
    }

    /**
     * Checks whether the scheme/protocol of {@code target} matches any of the supplied schemes
     * (case-insensitive).
     *
     * @param target a {@link URL}, {@link URI}, or string representation (may be {@code null})
     * @param schemes candidate schemes to match against
     * @return {@code true} if the extracted scheme matches any candidate
     */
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

    private static int parsePortNumber(String portText) {
        if (portText == null || portText.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < portText.length(); i++) {
            char ch = portText.charAt(i);
            if (ch < '0' || ch > '9') {
                return -1;
            }
        }
        try {
            int port = Integer.parseInt(portText);
            if (port >= 0 && port <= 65535) {
                return port;
            }
            return -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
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
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) {
                return null;
            }
            for (int j = 0; j < part.length(); j++) {
                char ch = part.charAt(j);
                if (ch < '0' || ch > '9') {
                    return null;
                }
            }
            try {
                int val = Integer.parseInt(part);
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

    private static byte[] parseIpv6(String text) {
        if (text == null || text.isEmpty() || text.indexOf(':') < 0) {
            return null;
        }
        int doubleColonIndex = text.indexOf("::");
        if (doubleColonIndex >= 0 && text.indexOf("::", doubleColonIndex + 2) >= 0) {
            return null;
        }

        int[] words = new int[8];
        if (doubleColonIndex >= 0) {
            String left = text.substring(0, doubleColonIndex);
            String right = text.substring(doubleColonIndex + 2);
            int[] headWords = new int[8];
            int headCount = parseIpv6Segment(left, headWords, false);
            if (headCount < 0) {
                return null;
            }
            int[] tailWords = new int[8];
            int tailCount = parseIpv6Segment(right, tailWords, true);
            if (tailCount < 0) {
                return null;
            }
            if (headCount + tailCount >= 8) {
                return null;
            }
            System.arraycopy(headWords, 0, words, 0, headCount);
            System.arraycopy(tailWords, 0, words, 8 - tailCount, tailCount);
        } else {
            int count = parseIpv6Segment(text, words, true);
            if (count != 8) {
                return null;
            }
        }

        byte[] bytes = new byte[16];
        for (int i = 0; i < 8; i++) {
            bytes[i * 2] = (byte) ((words[i] >>> 8) & 0xFF);
            bytes[i * 2 + 1] = (byte) (words[i] & 0xFF);
        }
        return bytes;
    }

    private static int parseIpv6Segment(String segment, int[] out, boolean allowTrailingIpv4) {
        if (segment.isEmpty()) {
            return 0;
        }
        if (segment.startsWith(":") || segment.endsWith(":")) {
            return -1;
        }
        String[] parts = segment.split(":", -1);
        int count = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) {
                return -1;
            }
            if (i == parts.length - 1 && allowTrailingIpv4 && part.indexOf('.') >= 0) {
                int[] ipv4 = parseIpv4(part);
                if (ipv4 == null || count + 2 > 8) {
                    return -1;
                }
                out[count] = (ipv4[0] << 8) | ipv4[1];
                count++;
                out[count] = (ipv4[2] << 8) | ipv4[3];
                count++;
            } else {
                if (part.length() > 4 || count >= 8) {
                    return -1;
                }
                for (int j = 0; j < part.length(); j++) {
                    if (!isHexDigit(part.charAt(j))) {
                        return -1;
                    }
                }
                out[count] = Integer.parseInt(part, 16);
                count++;
            }
        }
        return count;
    }

    private static int[] extractIpv4Mapped(byte[] ipv6) {
        for (int i = 0; i < 10; i++) {
            if (ipv6[i] != 0) {
                return null;
            }
        }
        if ((ipv6[10] & 0xFF) != 0xFF || (ipv6[11] & 0xFF) != 0xFF) {
            return null;
        }
        return new int[]{
                ipv6[12] & 0xFF,
                ipv6[13] & 0xFF,
                ipv6[14] & 0xFF,
                ipv6[15] & 0xFF
        };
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

    private static boolean isCloudMetadataIpv4(int[] o) {
        if (o[0] == 169 && o[1] == 254 && o[2] == 169 && o[3] == 254) {
            return true;
        }
        if (o[0] == 169 && o[1] == 254 && o[2] == 170 && o[3] == 2) {
            return true;
        }
        return o[0] == 100 && o[1] == 100 && o[2] == 100 && o[3] == 200;
    }

    private static boolean isIpv6LoopbackOrUnspecified(byte[] ipv6) {
        for (int i = 0; i < 15; i++) {
            if (ipv6[i] != 0) {
                return false;
            }
        }
        return ipv6[15] == 0 || ipv6[15] == 1;
    }

    private static boolean isIpv6LinkLocal(byte[] ipv6) {
        return (ipv6[0] & 0xFF) == 0xFE && (ipv6[1] & 0xC0) == 0x80;
    }

    private static boolean isIpv6UniqueLocal(byte[] ipv6) {
        return (ipv6[0] & 0xFE) == 0xFC;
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