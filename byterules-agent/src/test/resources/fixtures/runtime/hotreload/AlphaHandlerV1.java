import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
public class AlphaHandler implements RuleHandler {
    public void onExit(InvocationContext ctx) {
        ctx.setReturnValue("v1");
    }
}