import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
public class SocketGuard implements RuleHandler {
    public void onEnter(InvocationContext ctx) {
        ctx.audit(String.valueOf(ctx.arg(0)));
    }
}