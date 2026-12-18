import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class BlockShellExecHandler implements RuleHandler {

    private static final Set<String> BLOCKED_SHELLS = new HashSet<String>(
            Arrays.asList("sh", "bash", "zsh", "dash", "cmd", "powershell", "pwsh"));

    @Override
    public void onEnter(InvocationContext ctx) {
        if (!(ctx.self() instanceof ProcessBuilder)) {
            return;
        }
        ProcessBuilder pb = (ProcessBuilder) ctx.self();
        List<String> command = pb.command();
        if (command == null || command.isEmpty()) {
            return;
        }
        Object rawObj = command.get(0);
        if (rawObj == null) {
            return;
        }
        String rawExecutable = rawObj.toString();
        if (rawExecutable == null) {
            return;
        }
        String normalized = normalizeExecutableName(rawExecutable);
        if (BLOCKED_SHELLS.contains(normalized)) {
            String message = "Blocked shell execution '" + rawExecutable + "' by user '" + ctx.currentUser() + "'";
            ctx.audit("[BLOCK] " + message + " cmd=" + command);
            throw new SecurityException(message);
        }
    }

    private static String normalizeExecutableName(String raw) {
        String trimmed = raw.trim();
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        String baseName = trimmed;
        if (slash >= 0 && slash + 1 < trimmed.length()) {
            baseName = trimmed.substring(slash + 1);
        }
        String lower = baseName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".exe")) {
            return lower.substring(0, lower.length() - 4);
        }
        return lower;
    }
}
