import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;

import java.util.LinkedHashMap;
import java.util.Map;

public final class RedactPiiHandler implements RuleHandler {

    @Override
    @SuppressWarnings("unchecked")
    public void onExit(InvocationContext ctx) {
        Object returnValue = ctx.returnValue();
        if (!(returnValue instanceof Map)) {
            return;
        }
        Map<Object, Object> original = (Map<Object, Object>) returnValue;
        Map<Object, Object> redacted = new LinkedHashMap<Object, Object>(original);
        Object rawSsn = redacted.get("ssn");
        if (rawSsn != null) {
            String ssnStr = rawSsn.toString();
            String masked;
            if (ssnStr.length() >= 4) {
                masked = "***-**-" + ssnStr.substring(ssnStr.length() - 4);
            } else {
                masked = "***-**-****";
            }
            redacted.put("ssn", masked);
        }
        ctx.audit("[INJECT] Redacted customer SSN for user '" + ctx.currentUser() + "'");
        ctx.setReturnValue(redacted);
    }
}
