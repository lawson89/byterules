package io.byterules.bootstrap;

import java.time.Instant;
import java.util.Map;
import java.util.function.BiFunction;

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

    public String currentUser() {
        return AgentContext.getUser();
    }

    public void setCurrentUser(String user) {
        AgentContext.setUser(user);
    }

    public Object put(String key, Object value) {
        return AgentContext.put(key, value);
    }

    public Object get(String key) {
        return AgentContext.get(key);
    }

    public <T> T get(String key, Class<T> type) {
        return AgentContext.get(key, type);
    }

    public <T> T getOrDefault(String key, T defaultValue) {
        return AgentContext.getOrDefault(key, defaultValue);
    }

    public boolean containsKey(String key) {
        return AgentContext.containsKey(key);
    }

    public Object remove(String key) {
        return AgentContext.remove(key);
    }

    public Map<String, Object> contextSnapshot() {
        return AgentContext.snapshot();
    }

    public Object putGlobal(String key, Object value) {
        return AgentContext.putGlobal(key, value);
    }

    public Object putGlobalIfAbsent(String key, Object value) {
        return AgentContext.putGlobalIfAbsent(key, value);
    }

    public Object computeGlobal(String key, BiFunction<? super String, ? super Object, ?> remappingFunction) {
        return AgentContext.computeGlobal(key, remappingFunction);
    }

    public Object getGlobal(String key) {
        return AgentContext.getGlobal(key);
    }

    public <T> T getGlobal(String key, Class<T> type) {
        return AgentContext.getGlobal(key, type);
    }

    public <T> T getGlobalOrDefault(String key, T defaultValue) {
        return AgentContext.getGlobalOrDefault(key, defaultValue);
    }

    public boolean containsGlobalKey(String key) {
        return AgentContext.containsGlobalKey(key);
    }

    public Object removeGlobal(String key) {
        return AgentContext.removeGlobal(key);
    }

    public Map<String, Object> globalContextSnapshot() {
        return AgentContext.globalSnapshot();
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
