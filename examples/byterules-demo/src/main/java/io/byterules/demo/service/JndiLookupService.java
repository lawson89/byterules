package io.byterules.demo.service;

import javax.naming.InitialContext;
import javax.naming.NamingException;

/**
 * Demo service performing simulated JNDI lookups to exercise JNDI-blocking security rules.
 */
public final class JndiLookupService {

    private final DemoInitialContext context;

    /** Creates a {@link JndiLookupService}. */
    public JndiLookupService() {
        try {
            this.context = new DemoInitialContext();
        } catch (NamingException e) {
            throw new IllegalStateException("Failed to create DemoInitialContext", e);
        }
    }

    /** Performs a simulated JNDI lookup for {@code name} and returns the outcome. */
    public ServiceOutcome lookup(String name) {
        if (name == null || name.trim().isEmpty()) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "Empty JNDI name",
                    "Please provide a JNDI name or URL.",
                    "");
        }
        String trimmed = name.trim();
        try {
            Object resolved = context.lookup(trimmed);
            String lower = trimmed.toLowerCase();
            if (lower.startsWith("ldap://")
                    || lower.startsWith("ldaps://")
                    || lower.startsWith("rmi://")) {
                return new ServiceOutcome(
                        ServiceOutcome.Status.ALLOWED,
                        "Remote JNDI lookup NOT blocked",
                        "ByteRules did not intercept this remote JNDI lookup (no outbound network call was made).",
                        String.valueOf(resolved));
            }
            return new ServiceOutcome(
                    ServiceOutcome.Status.ALLOWED,
                    "JNDI lookup succeeded",
                    "Resolved local binding safely.",
                    String.valueOf(resolved));
        } catch (SecurityException se) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.BLOCKED,
                    "Blocked by ByteRules",
                    se.getMessage(),
                    "Target JNDI name: " + trimmed);
        } catch (NamingException ne) {
            return new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "JNDI naming error",
                    ne.getMessage(),
                    "Target JNDI name: " + trimmed);
        }
    }

    static final class DemoInitialContext extends InitialContext {

        DemoInitialContext() throws NamingException {
            super(true);
        }

        @Override
        public Object lookup(String name) throws NamingException {
            if ("java:comp/env/demo".equals(name)) {
                return "DemoDataSource[jdbc:h2:mem:byterules_demo]";
            }
            String lower = name.toLowerCase();
            if (lower.startsWith("ldap://")
                    || lower.startsWith("ldaps://")
                    || lower.startsWith("rmi://")) {
                return "SimulatedRemoteReference[" + name + "]";
            }
            throw new NamingException("Unknown JNDI binding: " + name);
        }
    }
}
