import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleMetadata;
import io.byterules.bootstrap.helpers.PiiHelpers;

import java.util.LinkedHashMap;
import java.util.Map;

public final class RedactPiiHandler extends AbstractRuleHandler {

    public RedactPiiHandler() {
    }

    public RedactPiiHandler(RuleMetadata metadata) {
        super(metadata);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void onExit(InvocationContext ctx) {
        Object returnValue = ctx.returnValue();
        if (!(returnValue instanceof Map)) {
            return;
        }
        Map<Object, Object> redacted = new LinkedHashMap<Object, Object>((Map<Object, Object>) returnValue);
        if (redacted.containsKey("ssn")) {
            redacted.put("ssn", PiiHelpers.maskSsn(redacted.get("ssn")));
        }
        audit(ctx, "[INJECT] Redacted customer SSN for user '" + ctx.currentUser() + "'");
        ctx.setReturnValue(redacted);
    }
}
