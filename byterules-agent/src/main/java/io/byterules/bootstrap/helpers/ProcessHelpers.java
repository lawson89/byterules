package io.byterules.bootstrap.helpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Stateless, null-tolerant process and command-line inspection helpers shared between JEXL rules
 * ({@code proc.*}) and Java handlers.
 */
public final class ProcessHelpers {

    /** Singleton instance exposed to JEXL rules as {@code proc}. */
    public static final ProcessHelpers INSTANCE = new ProcessHelpers();

    private static final Set<String> SHELL_NAMES = Collections.unmodifiableSet(new HashSet<>(
            Arrays.asList("sh", "bash", "zsh", "dash", "ash", "ksh", "csh", "tcsh", "cmd", "powershell", "pwsh")));

    private ProcessHelpers() {
    }

    /**
     * Extracts the command token list from a {@link ProcessBuilder} target or from the first
     * invocation argument ({@code String[]}, {@link List}, or whitespace-delimited command string).
     *
     * @param self the invoked target object (may be {@code null})
     * @param args the invocation arguments (may be {@code null})
     * @return an unmodifiable list of non-null command tokens, or an empty list if unavailable
     */
    public static List<String> command(Object self, Object[] args) {
        if (self instanceof ProcessBuilder) {
            List<String> cmd = ((ProcessBuilder) self).command();
            if (cmd != null) {
                return Collections.unmodifiableList(new ArrayList<>(cmd));
            }
        }
        if (args == null || args.length == 0 || args[0] == null) {
            return Collections.emptyList();
        }
        Object first = args[0];
        if (first instanceof String[]) {
            String[] arr = (String[]) first;
            List<String> result = new ArrayList<>(arr.length);
            for (String item : arr) {
                if (item != null) {
                    result.add(item);
                }
            }
            return Collections.unmodifiableList(result);
        }
        if (first instanceof List<?>) {
            List<?> list = (List<?>) first;
            List<String> result = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
            return Collections.unmodifiableList(result);
        }
        String text = String.valueOf(first).trim();
        if (text.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(Arrays.asList(text.split("\\s+")));
    }

    /**
     * Normalizes a command path to its lower-case base executable name with any trailing
     * {@code .exe} suffix stripped.
     *
     * @param raw the executable path or name (may be {@code null})
     * @return the normalized executable name, or an empty string if {@code raw} is {@code null} or
     *     blank
     */
    public static String executableName(Object raw) {
        if (raw == null) {
            return "";
        }
        String text = String.valueOf(raw).trim();
        if (text.isEmpty()) {
            return "";
        }
        int slash = Math.max(text.lastIndexOf('/'), text.lastIndexOf('\\'));
        String base = text;
        if (slash >= 0) {
            base = text.substring(slash + 1);
        }
        String lower = base.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".exe")) {
            return lower.substring(0, lower.length() - 4);
        }
        return lower;
    }

    /**
     * Returns {@code true} if the executable name corresponds to a known POSIX or Windows command
     * shell (such as {@code sh}, {@code bash}, {@code cmd}, {@code powershell}, or {@code pwsh}).
     *
     * @param raw the executable path or name (may be {@code null})
     * @return {@code true} if {@code raw} names a known shell executable
     */
    public static boolean isShell(Object raw) {
        String name = executableName(raw);
        if (name.isEmpty()) {
            return false;
        }
        return SHELL_NAMES.contains(name);
    }
}
