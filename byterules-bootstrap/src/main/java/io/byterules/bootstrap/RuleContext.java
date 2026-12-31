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

    /**
     * Reserved attribute key storing the current principal/user identifier for the thread.
     */
    public static final String USER_KEY = "user";

    private static final ThreadLocal<Map<String, Object>> THREAD_LOCAL = new ThreadLocal<>();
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
                this.previousSnapshot = new HashMap<>(current);
            }
        } else {
            this.previousSnapshot = null;
        }
        this.closed = false;
    }

    /**
     * Opens a new scoped {@code RuleContext} bound to the current thread, snapshotting any prior
     * thread-local state so {@link #close()} can restore it.
     *
     * <p>Called by application request boundaries, servlet filters, or tests in a
     * {@code try-with-resources} block.
     *
     * @return a new scoped {@link RuleContext} instance
     */
    public static RuleContext open() {
        return new RuleContext(true);
    }

    /**
     * Returns a zero-allocation, thread-backed view of the active {@code RuleContext} for the
     * current thread. Calling {@link #close()} on this view is a no-op so downstream code cannot
     * prematurely close an enclosing {@link #open()} scope.
     *
     * <p>Called by {@link InvocationContext#ruleContext()}, rule handlers, and application code
     * reading or updating attributes on the current thread.
     *
     * @return the shared non-owning {@link RuleContext} view (never {@code null})
     */
    public static RuleContext current() {
        return CURRENT_VIEW;
    }

    /**
     * Returns the thread-safe JVM-global shared context store.
     *
     * <p>Called by rule handlers or host applications sharing state across threads.
     *
     * @return the singleton {@link GlobalContext} instance (never {@code null})
     */
    public static GlobalContext global() {
        return GLOBAL_CONTEXT;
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

    /**
     * Stores an attribute in the current thread's context, or removes it when {@code value} is
     * {@code null}.
     *
     * @param key the non-blank attribute key
     * @param value the attribute value, or {@code null} to remove the key
     * @return the previous value associated with {@code key}, or {@code null} if none
     * @throws IllegalStateException if this is a scoped context that has already been closed
     * @throws IllegalArgumentException if {@code key} is {@code null} or blank
     */
    public Object put(String key, Object value) {
        ensureOpen();
        requireValidKey(key);
        if (value == null) {
            return remove(key);
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            map = new HashMap<>();
            THREAD_LOCAL.set(map);
        }
        return map.put(key, value);
    }

    private void rollbackIfScoped() {
        if (scoped) {
            close();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T valueOrDefault(Object value, T defaultValue) {
        if (value == null) {
            return defaultValue;
        }
        return (T) value;
    }

    private static Map<String, Object> snapshotMap(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<>(map));
    }

    /**
     * Fluently stores an attribute in the current thread's context (removing it when {@code value}
     * is {@code null}).
     *
     * <p>If an error occurs on a scoped context (for example, an invalid key), the scope is
     * automatically rolled back via {@link #close()} before the exception is rethrown so callers
     * initializing inside {@code try-with-resources} do not leak thread-local state.
     *
     * @param key the non-blank attribute key
     * @param value the attribute value, or {@code null} to remove the key
     * @return {@code this} context instance for chaining
     * @throws IllegalStateException if this is a scoped context that has already been closed
     * @throws IllegalArgumentException if {@code key} is {@code null} or blank
     */
    public RuleContext with(String key, Object value) {
        ensureOpen();
        try {
            put(key, value);
        } catch (RuntimeException | Error e) {
            rollbackIfScoped();
            throw e;
        }
        return this;
    }

    /**
     * Returns the attribute value stored under {@code key} on the current thread.
     *
     * @param key the attribute key (may be {@code null} or blank)
     * @return the stored value, or {@code null} if {@code key} is {@code null}/blank or absent
     */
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

    /**
     * Returns the attribute value stored under {@code key}, cast to {@code type}.
     *
     * @param <T> the expected attribute type
     * @param key the attribute key (may be {@code null} or blank)
     * @param type the target class to cast to (must not be {@code null})
     * @return the typed value, or {@code null} if {@code key} is absent or blank
     * @throws IllegalArgumentException if {@code type} is {@code null}
     * @throws ClassCastException if the stored value is non-null and not an instance of
     *     {@code type}
     */
    public <T> T get(String key, Class<T> type) {
        return castValue(key, get(key), type);
    }

    /**
     * Returns the attribute value stored under {@code key}, or {@code defaultValue} if absent.
     *
     * @param <T> the expected value type
     * @param key the attribute key (may be {@code null} or blank)
     * @param defaultValue fallback value returned when the key is missing or blank
     * @return the stored value cast unchecked to {@code T}, or {@code defaultValue}
     */
    public <T> T getOrDefault(String key, T defaultValue) {
        return valueOrDefault(get(key), defaultValue);
    }

    /**
     * Reports whether an attribute is stored under {@code key} on the current thread.
     *
     * @param key the attribute key (may be {@code null} or blank)
     * @return {@code true} if present; {@code false} if {@code key} is {@code null}/blank or absent
     */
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

    /**
     * Removes the attribute stored under {@code key} from the current thread's context.
     *
     * <p>Clears the underlying {@link ThreadLocal} entry completely when the map becomes empty.
     *
     * @param key the attribute key (may be {@code null} or blank)
     * @return the removed value, or {@code null} if {@code key} was {@code null}/blank or absent
     * @throws IllegalStateException if this is a scoped context that has already been closed
     */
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

    /**
     * Returns an unmodifiable snapshot copy of all attributes currently bound to this thread.
     *
     * @return an unmodifiable map snapshot (empty if no attributes are set; never {@code null})
     */
    public Map<String, Object> snapshot() {
        return snapshotMap(THREAD_LOCAL.get());
    }

    /**
     * Removes all attributes from the current thread's context and clears the underlying
     * {@link ThreadLocal}.
     *
     * @throws IllegalStateException if this is a scoped context that has already been closed
     */
    public void clear() {
        ensureOpen();
        THREAD_LOCAL.remove();
    }

    /**
     * Sets or clears the principal/user attribute ({@link #USER_KEY}) on the current thread.
     *
     * @param user the user identifier to store, or {@code null}/blank to remove {@link #USER_KEY}
     * @throws IllegalStateException if this is a scoped context that has already been closed
     */
    public void setUser(String user) {
        ensureOpen();
        if (user == null || user.trim().isEmpty()) {
            remove(USER_KEY);
            return;
        }
        put(USER_KEY, user);
    }

    /**
     * Fluently sets or clears the principal/user attribute ({@link #USER_KEY}) on the current
     * thread.
     *
     * <p>If an error occurs on a scoped context, the scope is automatically rolled back via
     * {@link #close()} before rethrowing.
     *
     * @param user the user identifier to store, or {@code null}/blank to remove {@link #USER_KEY}
     * @return {@code this} context instance for chaining
     * @throws IllegalStateException if this is a scoped context that has already been closed
     */
    public RuleContext withUser(String user) {
        ensureOpen();
        try {
            setUser(user);
        } catch (RuntimeException | Error e) {
            rollbackIfScoped();
            throw e;
        }
        return this;
    }

    /**
     * Returns the principal/user attribute ({@link #USER_KEY}) bound to the current thread.
     *
     * @return the user string (converted via {@link String#valueOf(Object)} if stored as a
     *     non-{@link String}), or {@code null} if unset
     */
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

    /**
     * Returns the principal/user attribute ({@link #USER_KEY}), or {@code defaultUser} if unset.
     *
     * @param defaultUser fallback user identifier when {@link #getUser()} returns {@code null}
     * @return the current user string, or {@code defaultUser}
     */
    public String getUserOrDefault(String defaultUser) {
        String user = getUser();
        if (user == null) {
            return defaultUser;
        }
        return user;
    }

    /**
     * Restores the thread-local state snapshotted when this scoped context was opened (or removes
     * the {@link ThreadLocal} completely if no prior state existed).
     *
     * <p>Idempotent on scoped contexts and a no-op on the non-owning view returned by
     * {@link #current()}.
     */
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
     *
     * <p>Backed by a {@link ConcurrentHashMap} for sharing cross-thread state across rule handlers
     * and host application components.
     */
    public static final class GlobalContext {

        private final ConcurrentHashMap<String, Object> store = new ConcurrentHashMap<>();

        private GlobalContext() {
        }

        /**
         * Stores an attribute globally, or removes it when {@code value} is {@code null}.
         *
         * @param key the non-blank attribute key
         * @param value the attribute value, or {@code null} to remove the key
         * @return the previous value associated with {@code key}, or {@code null} if none
         * @throws IllegalArgumentException if {@code key} is {@code null} or blank
         */
        public Object put(String key, Object value) {
            requireValidKey(key);
            if (value == null) {
                return store.remove(key);
            }
            return store.put(key, value);
        }

        /**
         * Stores an attribute globally if {@code key} is not already mapped.
         *
         * <p>When {@code value} is {@code null}, performs a read-only lookup and returns the
         * currently mapped value (or {@code null}) without mutating the map.
         *
         * @param key the non-blank attribute key
         * @param value the attribute value to insert if absent (may be {@code null})
         * @return the existing value if present, or {@code null} if inserted (or absent when
         *     {@code value} is {@code null})
         * @throws IllegalArgumentException if {@code key} is {@code null} or blank
         */
        public Object putIfAbsent(String key, Object value) {
            requireValidKey(key);
            if (value == null) {
                return store.get(key);
            }
            return store.putIfAbsent(key, value);
        }

        /**
         * Atomically computes a new mapping for {@code key} using the supplied remapping function.
         *
         * <p>Returning {@code null} from {@code remappingFunction} removes the mapping for
         * {@code key}.
         *
         * @param key the non-blank attribute key
         * @param remappingFunction the function to compute a value (must not be {@code null})
         * @return the new value associated with {@code key}, or {@code null} if removed/absent
         * @throws IllegalArgumentException if {@code key} is {@code null}/blank or
         *     {@code remappingFunction} is {@code null}
         */
        public Object compute(String key, BiFunction<? super String, ? super Object, ?> remappingFunction) {
            requireValidKey(key);
            if (remappingFunction == null) {
                throw new IllegalArgumentException("Remapping function must not be null");
            }
            return store.compute(key, remappingFunction);
        }

        /**
         * Returns the global attribute stored under {@code key}.
         *
         * @param key the attribute key (may be {@code null} or blank)
         * @return the stored value, or {@code null} if {@code key} is {@code null}/blank or absent
         */
        public Object get(String key) {
            if (isBlankKey(key)) {
                return null;
            }
            return store.get(key);
        }

        /**
         * Returns the global attribute stored under {@code key}, cast to {@code type}.
         *
         * @param <T> the expected attribute type
         * @param key the attribute key (may be {@code null} or blank)
         * @param type the target class to cast to (must not be {@code null})
         * @return the typed value, or {@code null} if {@code key} is absent or blank
         * @throws IllegalArgumentException if {@code type} is {@code null}
         * @throws ClassCastException if the stored value is non-null and not an instance of
         *     {@code type}
         */
        public <T> T get(String key, Class<T> type) {
            return castValue(key, get(key), type);
        }

        /**
         * Returns the global attribute stored under {@code key}, or {@code defaultValue} if absent.
         *
         * @param <T> the expected value type
         * @param key the attribute key (may be {@code null} or blank)
         * @param defaultValue fallback value returned when the key is missing or blank
         * @return the stored value cast unchecked to {@code T}, or {@code defaultValue}
         */
        public <T> T getOrDefault(String key, T defaultValue) {
            return valueOrDefault(get(key), defaultValue);
        }

        /**
         * Reports whether a global attribute is stored under {@code key}.
         *
         * @param key the attribute key (may be {@code null} or blank)
         * @return {@code true} if present; {@code false} if {@code key} is {@code null}/blank or
         *     absent
         */
        public boolean containsKey(String key) {
            if (isBlankKey(key)) {
                return false;
            }
            return store.containsKey(key);
        }

        /**
         * Removes the global attribute stored under {@code key}.
         *
         * @param key the attribute key (may be {@code null} or blank)
         * @return the removed value, or {@code null} if {@code key} was {@code null}/blank or
         *     absent
         */
        public Object remove(String key) {
            if (isBlankKey(key)) {
                return null;
            }
            return store.remove(key);
        }

        /**
         * Returns an unmodifiable snapshot copy of all global attributes.
         *
         * @return an unmodifiable map snapshot (empty if no attributes are set; never {@code null})
         */
        public Map<String, Object> snapshot() {
            return snapshotMap(store);
        }

        /**
         * Removes all attributes from the global context store.
         */
        public void clear() {
            store.clear();
        }
    }
}
