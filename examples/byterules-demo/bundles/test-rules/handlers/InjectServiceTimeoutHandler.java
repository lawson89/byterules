import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;

/**
 * Demo test-mode handler injecting a synthetic timeout exception into health-check calls.
 */
public final class InjectServiceTimeoutHandler implements RuleHandler {

    /** {@inheritDoc} */
    @Override
    public void onEnter(InvocationContext ctx) {
        ctx.audit("[TEST] Injecting simulated gateway timeout in " + ctx.signature());
        throw new IllegalStateException("Simulated downstream gateway timeout (504 Gateway Timeout)");
    }
}
