package io.byterules.bootstrap;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

public final class AgentContext {

    public static final String USER_KEY = "user";

    private static final ThreadLocal<Map<String, Object>> THREAD_LOCAL = new ThreadLocal<Map<String, Object>>();
    private static final ConcurrentHashMap<String, Object> GLOBAL = new ConcurrentHashMap<String, Object>();

    private AgentContext() {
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

    // --- Per-thread context ---

    public static Object put(String key, Object value) {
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

    public static Object get(String key) {
        if (isBlankKey(key)) {
            return null;
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            return null;
        }
        return map.get(key);
    }

    public static <T> T get(String key, Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("Target type must not be null");
        }
        return castValue(key, get(key), type);
    }

    @SuppressWarnings("unchecked")
    public static <T> T getOrDefault(String key, T defaultValue) {
        Object value = get(key);
        if (value == null) {
            return defaultValue;
        }
        return (T) value;
    }

    public static boolean containsKey(String key) {
        if (isBlankKey(key)) {
            return false;
        }
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null) {
            return false;
        }
        return map.containsKey(key);
    }

    public static Object remove(String key) {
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

    public static Map<String, Object> snapshot() {
        Map<String, Object> map = THREAD_LOCAL.get();
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<String, Object>(map));
    }

    public static void clear() {
        THREAD_LOCAL.remove();
    }

    public static Scope openScope() {
        return new Scope();
    }

    public static Scope with(String key, Object value) {
        return openScope().with(key, value);
    }

    // --- User convenience helpers ---

    public static void setUser(String user) {
        if (user == null || user.trim().isEmpty()) {
            remove(USER_KEY);
            return;
        }
        put(USER_KEY, user);
    }

    public static String getUser() {
        Object value = get(USER_KEY);
        if (value == null) {
            return null;
        }
        if (value instanceof String) {
            return (String) value;
        }
        return String.valueOf(value);
    }

    public static String getUserOrDefault(String defaultUser) {
        String user = getUser();
        if (user == null) {
            return defaultUser;
        }
        return user;
    }

    public static Scope withUser(String user) {
        return openScope().withUser(user);
    }

    // --- JVM-global context ---

    public static Object putGlobal(String key, Object value) {
        requireValidKey(key);
        if (value == null) {
            return GLOBAL.remove(key);
        }
        return GLOBAL.put(key, value);
    }

    public static Object putGlobalIfAbsent(String key, Object value) {
        requireValidKey(key);
        if (value == null) {
            return GLOBAL.get(key);
        }
        return GLOBAL.putIfAbsent(key, value);
    }

    public static Object computeGlobal(String key, BiFunction<? super String, ? super Object, ?> remappingFunction) {
        requireValidKey(key);
        if (remappingFunction == null) {
            throw new IllegalArgumentException("Remapping function must not be null");
        }
        return GLOBAL.compute(key, remappingFunction);
    }

    public static Object getGlobal(String key) {
        if (isBlankKey(key)) {
            return null;
        }
        return GLOBAL.get(key);
    }

    public static <T> T getGlobal(String key, Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("Target type must not be null");
        }
        return castValue(key, getGlobal(key), type);
    }

    @SuppressWarnings("unchecked")
    public static <T> T getGlobalOrDefault(String key, T defaultValue) {
        Object value = getGlobal(key);
        if (value == null) {
            return defaultValue;
        }
        return (T) value;
    }

    public static boolean containsGlobalKey(String key) {
        if (isBlankKey(key)) {
            return false;
        }
        return GLOBAL.containsKey(key);
    }

    public static Object removeGlobal(String key) {
        if (isBlankKey(key)) {
            return null;
        }
        return GLOBAL.remove(key);
    }

    public static Map<String, Object> globalSnapshot() {
        if (GLOBAL.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<String, Object>(GLOBAL));
    }

    public static void clearGlobal() {
        GLOBAL.clear();
    }

    public static void clearAll() {
        clear();
        clearGlobal();
    }

    public static final class Scope implements AutoCloseable {

        private Map<String, Object> previousSnapshot;
        private boolean closed;

        private Scope() {
            Map<String, Object> current = THREAD_LOCAL.get();
            if (current == null || current.isEmpty()) {
                this.previousSnapshot = null;
            } else {
                this.previousSnapshot = new HashMap<String, Object>(current);
            }
            this.closed = false;
        }

        private void ensureOpen() {
            if (closed) {
                throw new IllegalStateException("AgentContext.Scope is already closed");
            }
        }

        public Scope with(String key, Object value) {
            ensureOpen();
            try {
                AgentContext.put(key, value);
            } catch (RuntimeException e) {
                close();
                throw e;
            } catch (Error e) {
                close();
                throw e;
            }
            return this;
        }

        public Scope withUser(String user) {
            ensureOpen();
            try {
                AgentContext.setUser(user);
            } catch (RuntimeException e) {
                close();
                throw e;
            } catch (Error e) {
                close();
                throw e;
            }
            return this;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            Map<String, Object> toRestore = this.previousSnapshot;
            this.previousSnapshot = null;
            if (toRestore == null) {
                AgentContext.clear();
            } else {
                THREAD_LOCAL.set(toRestore);
            }
        }
    }
}
