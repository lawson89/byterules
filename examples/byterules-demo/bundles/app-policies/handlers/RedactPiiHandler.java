import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.helpers.PiiHelpers;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Demo policy handler redacting sensitive PII keys from returned customer profile maps.
 */
public final class RedactPiiHandler extends AbstractRuleHandler {

    /** {@inheritDoc} */
    @Override
    public void onExit(InvocationContext ctx) {
        Map<?, ?> profile = returnMap(ctx);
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
