package io.byterules.bootstrap;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * Request- or thread-scoped execution context holding cross-cutting metadata (such as user identity,
 * request ID, tenant, and roles) for ByteRules rule evaluation.
 *
 * <p>Unlike {@link InvocationContext}, which represents a single intercepted method invocation,
 * {@code RuleContext} spans the lifetime of a logical operation or thread boundary. Callers should
 * open a managed scope via {@link #open()} in a {@code try-with-resources} block:
 *
 * <pre>{@code
 * try (RuleContext ctx = RuleContext.open().withUser("alice").with("requestId", "req-42")) {
 *     // RuleDispatcher and InvocationContext.ruleContext() observe this thread-local state
 * }
 * }</pre>
 *
 * <p>Calling {@link #close()} restores the exact prior thread state (or removes the underlying
 * {@link ThreadLocal} completely if none existed), preventing pooled-thread leaks even if
 * downstream code mutated {@link #current()} inside the block. Callers accessing {@link #current()}
 * outside an {@link #open()} block receive a non-owning thread-backed view (whose {@link #close()}
 * is a no-op) and are responsible for explicit cleanup via {@link #clear()}.
 *
 * <p>JVM-global shared state is separated behind {@link #global()}.
 */
public final class RuleContext implements AutoCloseable {

    public static final String USER_KEY = "user";

    private static final ThreadLocal<Map<String, Object>> THREAD_LOCAL = new ThreadLocal<Map<String, Object>>();
    private static final RuleContext CURRENT_VIEW = new RuleContext(false);
    private static final GlobalContext GLOBAL_CONTEXT = new GlobalContext();

    private final boolean scoped;
    private Map<String, Object> previousSnapshot;
    private boolean closed;

    private RuleContext(boolean scoped) {
        this.scoped = scoped;
        if (scoped) {
            Map<String, Object> current = THREAD_LOCAL.get();
            if (current == null || current.isEmpty()) {
                this.previousSnapshot = null;
            } else {
                this.previousSnapshot = new HashMap<String, Object>(current);
            }
        } else {
            this.previousSnapshot = null;
        }
        this.closed = false;
    }

    /**
     * Opens a new scoped {@code RuleContext} bound to the current thread, snapshotting any prior
     * thread-local state so {@link #close()} can restore it.
     */
    public static RuleContext open() {
        return new RuleContext(true);
    }

    /**
     * Returns a zero-allocation, thread-backed view of the active {@code RuleContext} for the
     * current thread. Calling {@link #close()} on this view is a no-op so downstream code cannot
     * prematurely close an enclosing {@link #open()} scope.
     */
    public static RuleContext current() {
        return CURRENT_VIEW;
    }

    /**
     * Returns the JVM-global shared context store.
     */
    public static GlobalContext global() {
        return GLOBAL_CONTEXT;
    }

    /**
     * Clears all entries from the JVM-global shared context store.
     */
    public static void clearGlobal() {
        GLOBAL_CONTEXT.clear();
    }

    private static boolean isBlankKey(String key) {
        return key == null || key.trim().isEmpty();
    }

    private static String requireValidKey(String key) {
        if (isBlankKey(key)) {
            throw new IllegalArgumentException("Context key must not be null or blank");
        }
        return key;
    }

    private static <T> T castValue(String key, Object value, Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("Target type must not be null");
        }
        if (value == null) {
            return null;
        }
        if (!type.isInstance(value)) {
            throw new ClassCastException(
                    "Context value for key '" + key + "' of type " + value.getClass().getName()
                            + " cannot be cast to " + type.getName());
        }
        return type.cast(value);
    }

    private void ensureOpen() {
        if (scoped && closed) {
            throw new IllegalStateException("RuleContext is already closed");
        }
    }

    public Object put(String key, Object value) {
        ensureOpen();
        requireValidKey(key);
        if (value == null) {
            return remove(key);
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            map = new HashMap<String, Object>();
            THREAD_LOCAL.set(map);
        }
        return map.put(key, value);
    }

    public RuleContext with(String key, Object value) {
        ensureOpen();
        try {
            put(key, value);
        } catch (RuntimeException e) {
            if (scoped) {
                close();
            }
            throw e;
        } catch (Error e) {
            if (scoped) {
                close();
            }
            throw e;
        }
        return this;
    }

    public Object get(String key) {
        if (isBlankKey(key)) {
            return null;
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            return null;
        }
        return map.get(key);
    }

    public <T> T get(String key, Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("Target type must not be null");
        }
        return castValue(key, get(key), type);
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrDefault(String key, T defaultValue) {
        Object value = get(key);
        if (value == null) {
            return defaultValue;
        }
        return (T) value;
    }

    public boolean containsKey(String key) {
        if (isBlankKey(key)) {
            return false;
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            return false;
        }
        return map.containsKey(key);
    }

    public Object remove(String key) {
        ensureOpen();
        if (isBlankKey(key)) {
            return null;
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            return null;
        }
        Object removed = map.remove(key);
        if (map.isEmpty()) {
            THREAD_LOCAL.remove();
        }
        return removed;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<String, Object>(map));
    }

    public void clear() {
        ensureOpen();
        THREAD_LOCAL.remove();
    }

    public void setUser(String user) {
        ensureOpen();
        if (user == null || user.trim().isEmpty()) {
            remove(USER_KEY);
            return;
        }
        put(USER_KEY, user);
    }

    public RuleContext withUser(String user) {
        ensureOpen();
        try {
            setUser(user);
        } catch (RuntimeException e) {
            if (scoped) {
                close();
            }
            throw e;
        } catch (Error e) {
            if (scoped) {
                close();
            }
            throw e;
        }
        return this;
    }

    public String getUser() {
        Object value = get(USER_KEY);
        if (value == null) {
            return null;
        }
        if (value instanceof String) {
            return (String) value;
        }
        return String.valueOf(value);
    }

    public String getUserOrDefault(String defaultUser) {
        String user = getUser();
        if (user == null) {
            return defaultUser;
        }
        return user;
    }

    @Override
    public void close() {
        if (!scoped || closed) {
            return;
        }
        closed = true;
        Map<String, Object> toRestore = this.previousSnapshot;
        this.previousSnapshot = null;
        if (toRestore == null) {
            THREAD_LOCAL.remove();
        } else {
            THREAD_LOCAL.set(toRestore);
        }
    }

    /**
     * Thread-safe JVM-global shared context store accessible via {@link RuleContext#global()}.
     */
    public static final class GlobalContext {

        private final ConcurrentHashMap<String, Object> store = new ConcurrentHashMap<String, Object>();

        private GlobalContext() {
        }

        public Object put(String key, Object value) {
            requireValidKey(key);
            if (value == null) {
                return store.remove(key);
            }
            return store.put(key, value);
        }

        public Object putIfAbsent(String key, Object value) {
            requireValidKey(key);
            if (value == null) {
                return store.get(key);
            }
            return store.putIfAbsent(key, value);
        }

        public Object compute(String key, BiFunction<? super String, ? super Object, ?> remappingFunction) {
            requireValidKey(key);
            if (remappingFunction == null) {
                throw new IllegalArgumentException("Remapping function must not be null");
            }
            return store.compute(key, remappingFunction);
        }

        public Object get(String key) {
            if (isBlankKey(key)) {
                return null;
            }
            return store.get(key);
        }

        public <T> T get(String key, Class<T> type) {
            if (type == null) {
                throw new IllegalArgumentException("Target type must not be null");
            }
            return castValue(key, get(key), type);
        }

        @SuppressWarnings("unchecked")
        public <T> T getOrDefault(String key, T defaultValue) {
            Object value = get(key);
            if (value == null) {
                return defaultValue;
            }
            return (T) value;
        }

        public boolean containsKey(String key) {
            if (isBlankKey(key)) {
                return false;
            }
            return store.containsKey(key);
        }

        public Object remove(String key) {
            if (isBlankKey(key)) {
                return null;
            }
            return store.remove(key);
        }

        public Map<String, Object> snapshot() {
            if (store.isEmpty()) {
                return Collections.emptyMap();
            }
            return Collections.unmodifiableMap(new HashMap<String, Object>(store));
        }

        public void clear() {
            store.clear();
        }
    }
}
