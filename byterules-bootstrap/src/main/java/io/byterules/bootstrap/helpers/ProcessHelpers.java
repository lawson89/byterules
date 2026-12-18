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

    public static final ProcessHelpers INSTANCE = new ProcessHelpers();

    private static final Set<String> SHELL_NAMES = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("sh", "bash", "zsh", "dash", "ash", "ksh", "csh", "tcsh", "cmd", "powershell", "pwsh")));

    private ProcessHelpers() {
    }

    public static List<String> command(Object self, Object[] args) {
        if (self instanceof ProcessBuilder) {
            List<String> cmd = ((ProcessBuilder) self).command();
            if (cmd != null) {
                return Collections.unmodifiableList(new ArrayList<String>(cmd));
            }
        }
        if (args == null || args.length == 0 || args[0] == null) {
            return Collections.emptyList();
        }
        Object first = args[0];
        if (first instanceof String[]) {
            String[] arr = (String[]) first;
            List<String> result = new ArrayList<String>(arr.length);
            for (String item : arr) {
                if (item != null) {
                    result.add(item);
                }
            }
            return Collections.unmodifiableList(result);
        }
        if (first instanceof List<?>) {
            List<?> list = (List<?>) first;
            List<String> result = new ArrayList<String>(list.size());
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

    public static boolean isShell(Object raw) {
        String name = executableName(raw);
        if (name.isEmpty()) {
            return false;
        }
        return SHELL_NAMES.contains(name);
    }
}
