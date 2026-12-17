package io.byterules.bootstrap;

public final class AgentContext {

    private static final ThreadLocal<String> CURRENT_USER = new ThreadLocal<String>();

    private AgentContext() {
    }

    public static void set(String user) {
        if (user == null || user.trim().isEmpty()) {
            CURRENT_USER.remove();
            return;
        }
        CURRENT_USER.set(user);
    }

    public static String get() {
        return CURRENT_USER.get();
    }

    public static String getOrDefault(String defaultUser) {
        String user = CURRENT_USER.get();
        if (user == null) {
            return defaultUser;
        }
        return user;
    }

    public static void clear() {
        CURRENT_USER.remove();
    }

    public static Scope withUser(String user) {
        return new Scope(user);
    }

    public static final class Scope implements AutoCloseable {

        private final String previousUser;

        private Scope(String user) {
            this.previousUser = AgentContext.get();
            AgentContext.set(user);
        }

        @Override
        public void close() {
            if (previousUser == null) {
                AgentContext.clear();
            } else {
                AgentContext.set(previousUser);
            }
        }
    }
}
