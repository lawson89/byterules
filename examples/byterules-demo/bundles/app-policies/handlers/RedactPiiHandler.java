import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.helpers.PiiHelpers;

import java.util.LinkedHashMap;
import java.util.Map;

public final class RedactPiiHandler extends AbstractRuleHandler {

    @Override
    public void onExit(InvocationContext ctx) {
        Map<?, ?> profile = (Map<?, ?>) returnValueAs(ctx, Map.class);
        if (profile == null) {
            return;
        }
        Map<Object, Object> redacted = new LinkedHashMap<Object, Object>(profile);
        if (redacted.containsKey("ssn")) {
            redacted.put("ssn", PiiHelpers.maskSsn(redacted.get("ssn")));
        }
        audit(ctx, "[INJECT] Redacted customer SSN for user '" + ctx.currentUser() + "'");
        ctx.setReturnValue(redacted);
    }
}
