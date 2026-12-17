package io.byterules.bootstrap;

import java.time.Instant;

/**
 * Per-invocation execution context created by {@link RuleDispatcher} for a single intercepted
 * method call.
 *
 * <p>Holds method-call details ({@link #signature()}, {@link #self()}, {@link #args()},
 * {@link #returnValue()}, {@link #thrown()}) along with return-value override tracking and
 * structured {@link #audit(String)} output. Request- and thread-scoped metadata is managed
 * separately by {@link RuleContext} and exposed via {@link #ruleContext()}.
 */
public final class InvocationContext {

    private static final Object[] EMPTY_ARGS = new Object[0];

    private final String signature;
    private final Object self;
    private final Object[] args;
    private Object returnValue;
    private boolean returnValueOverridden;
    private final Throwable thrown;
    private final AuditSink auditSink;

    public InvocationContext(String signature, Object self, Object[] args) {
        this(signature, self, args, null, null, null);
    }

    public InvocationContext(String signature, Object self, Object[] args, Object returnValue, Throwable thrown) {
        this(signature, self, args, returnValue, thrown, null);
    }

    public InvocationContext(
            String signature,
            Object self,
            Object[] args,
            Object returnValue,
            Throwable thrown,
            AuditSink auditSink) {
        if (signature == null) {
            this.signature = "";
        } else {
            this.signature = signature;
        }
        this.self = self;
        if (args == null) {
            this.args = EMPTY_ARGS;
        } else {
            this.args = args;
        }
        this.returnValue = returnValue;
        this.returnValueOverridden = false;
        this.thrown = thrown;
        if (auditSink == null) {
            this.auditSink = RuleDispatcher.getAuditSink();
        } else {
            this.auditSink = auditSink;
        }
    }

    public String signature() {
        return signature;
    }

    public String getSignature() {
        return signature;
    }

    public Object self() {
        return self;
    }

    public Object getSelf() {
        return self;
    }

    public Object[] args() {
        return args;
    }

    public Object[] getArgs() {
        return args;
    }

    public int argCount() {
        return args.length;
    }

    @SuppressWarnings("unchecked")
    public <T> T arg(int index) {
        if (index < 0 || index >= args.length) {
            throw new IndexOutOfBoundsException("Argument index " + index + " out of bounds for length " + args.length);
        }
        return (T) args[index];
    }

    public Object returnValue() {
        return returnValue;
    }

    public Object getReturnValue() {
        return returnValue;
    }

    public void setReturnValue(Object returnValue) {
        this.returnValue = returnValue;
        this.returnValueOverridden = true;
    }

    public boolean isReturnValueOverridden() {
        return returnValueOverridden;
    }

    public Throwable thrown() {
        return thrown;
    }

    public Throwable getThrown() {
        return thrown;
    }

    public RuleContext ruleContext() {
        return RuleContext.current();
    }

    public RuleContext getRuleContext() {
        return RuleContext.current();
    }

    public String currentUser() {
        return RuleContext.current().getUser();
    }

    public void audit(String msg) {
        String user = currentUser();
        if (user == null) {
            user = "anonymous";
        }
        String safeMsg;
        if (msg == null) {
            safeMsg = "";
        } else {
            safeMsg = msg;
        }
        String formatted = "[ByteRules][AUDIT][" + Instant.now().toString() + "][user=" + user + "][" + signature + "] " + safeMsg;
        auditSink.audit(formatted);
    }
}
