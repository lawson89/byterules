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

    /** Singleton instance exposed to JEXL rules as {@code text}. */
    public static final TextHelpers INSTANCE = new TextHelpers();

    private static final int MAX_PATTERN_CACHE_SIZE = 256;
    private static final ConcurrentHashMap<String, Pattern> PATTERN_CACHE =
            new ConcurrentHashMap<String, Pattern>();

    private TextHelpers() {
    }

    /**
     * Returns {@code true} if {@code value} is {@code null}, empty, or contains only whitespace.
     *
     * @param value the value to inspect (may be {@code null})
     * @return {@code true} if blank
     */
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

    /**
     * Returns {@code true} if {@code value} contains {@code needle} ignoring case.
     *
     * @param value the haystack value (may be {@code null})
     * @param needle the substring to search for (may be {@code null})
     * @return {@code true} if {@code needle} occurs inside {@code value}
     */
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

    /**
     * Returns {@code true} if {@code value} contains any non-empty entry in {@code needles}
     * ignoring case.
     *
     * @param value the haystack value (may be {@code null})
     * @param needles candidate substrings to search for
     * @return {@code true} if any needle matches
     */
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

    /**
     * Returns {@code true} if {@code value} starts with any non-empty entry in {@code prefixes}
     * ignoring case.
     *
     * @param value the value to inspect (may be {@code null})
     * @param prefixes candidate prefixes
     * @return {@code true} if any prefix matches
     */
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

    /**
     * Returns {@code true} if {@code value} ends with any non-empty entry in {@code suffixes}
     * ignoring case.
     *
     * @param value the value to inspect (may be {@code null})
     * @param suffixes candidate suffixes
     * @return {@code true} if any suffix matches
     */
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

    /**
     * Tests whether the full string representation of {@code value} matches {@code regex} using a
     * bounded compiled {@link Pattern} cache.
     *
     * @param value the value to test (may be {@code null})
     * @param regex the regular expression pattern (may be {@code null})
     * @return {@code true} if the full text matches, or {@code false} for {@code null} inputs or
     *     invalid regex syntax
     */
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
