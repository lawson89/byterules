import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;

public final class InjectServiceTimeoutHandler implements RuleHandler {

    @Override
    public void onEnter(InvocationContext ctx) {
        ctx.audit("[CHAOS] Injecting simulated gateway timeout in " + ctx.signature());
        throw new IllegalStateException("Simulated downstream gateway timeout (504 Gateway Timeout)");
    }
}
