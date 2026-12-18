package io.byterules.bootstrap.helpers;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Stateless, null-tolerant text matching helpers shared between JEXL rules ({@code text.*})
 * and Java handlers.
 */
public final class TextHelpers {

    public static final TextHelpers INSTANCE = new TextHelpers();

    private static final int MAX_PATTERN_CACHE_SIZE = 256;
    private static final ConcurrentHashMap<String, Pattern> PATTERN_CACHE =
            new ConcurrentHashMap<String, Pattern>();

    private TextHelpers() {
    }

    public static boolean isBlank(Object value) {
        if (value == null) {
            return true;
        }
        String text = String.valueOf(value);
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    public static boolean containsIgnoreCase(Object value, String needle) {
        if (value == null || needle == null) {
            return false;
        }
        if (needle.isEmpty()) {
            return true;
        }
        String haystack = String.valueOf(value).toLowerCase(Locale.ROOT);
        return haystack.contains(needle.toLowerCase(Locale.ROOT));
    }

    public static boolean containsAnyIgnoreCase(Object value, String... needles) {
        if (value == null || needles == null || needles.length == 0) {
            return false;
        }
        String haystack = String.valueOf(value).toLowerCase(Locale.ROOT);
        for (String needle : needles) {
            if (needle != null && !needle.isEmpty()
                    && haystack.contains(needle.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public static boolean startsWithAnyIgnoreCase(Object value, String... prefixes) {
        if (value == null || prefixes == null || prefixes.length == 0) {
            return false;
        }
        String text = String.valueOf(value).toLowerCase(Locale.ROOT);
        for (String prefix : prefixes) {
            if (prefix != null && !prefix.isEmpty()
                    && text.startsWith(prefix.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public static boolean endsWithAnyIgnoreCase(Object value, String... suffixes) {
        if (value == null || suffixes == null || suffixes.length == 0) {
            return false;
        }
        String text = String.valueOf(value).toLowerCase(Locale.ROOT);
        for (String suffix : suffixes) {
            if (suffix != null && !suffix.isEmpty()
                    && text.endsWith(suffix.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public static boolean matches(Object value, String regex) {
        if (value == null || regex == null) {
            return false;
        }
        Pattern pattern = getCachedPattern(regex);
        if (pattern == null) {
            return false;
        }
        return pattern.matcher(String.valueOf(value)).matches();
    }

    private static Pattern getCachedPattern(String regex) {
        Pattern existing = PATTERN_CACHE.get(regex);
        if (existing != null) {
            return existing;
        }
        try {
            Pattern compiled = Pattern.compile(regex);
            if (PATTERN_CACHE.size() >= MAX_PATTERN_CACHE_SIZE) {
                PATTERN_CACHE.clear();
            }
            Pattern raced = PATTERN_CACHE.putIfAbsent(regex, compiled);
            if (raced != null) {
                return raced;
            }
            return compiled;
        } catch (PatternSyntaxException ignored) {
            return null;
        }
    }
}
