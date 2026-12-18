import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
public class OverrideReturnHandler implements RuleHandler {
    public void onExit(InvocationContext ctx) {
        ctx.setReturnValue(Integer.valueOf(((Integer) ctx.returnValue()).intValue() + 100));
    }
}