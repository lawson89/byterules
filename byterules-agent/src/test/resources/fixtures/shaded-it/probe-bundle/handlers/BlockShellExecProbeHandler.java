import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;

public final class BlockShellExecProbeHandler implements RuleHandler {
    public void onEnter(InvocationContext ctx) {
        throw new SecurityException("Shell execution blocked by shaded Janino handler");
    }
}
