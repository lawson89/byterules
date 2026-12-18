import com.isolated.CustomToken;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
public class TokenGuard implements RuleHandler {
    public void onEnter(InvocationContext ctx) {
        ctx.audit(new CustomToken().token());
    }
}