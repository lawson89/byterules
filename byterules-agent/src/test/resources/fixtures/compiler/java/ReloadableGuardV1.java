import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
public class ReloadableGuard implements RuleHandler {
    public void onEnter(InvocationContext ctx) { ctx.audit(String.valueOf(1)); }
}