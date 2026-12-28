package io.byterules.testtargets;

import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.naming.InitialContext;
import javax.naming.NamingException;

public final class ShadedAgentProbeMain {

    private ShadedAgentProbeMain() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Expected mode argument: standard or test-mode");
        }
        String mode = args[0];
        if ("standard".equals(mode)) {
            runStandardMode();
            System.out.println("PROBE_STANDARD_OK");
            return;
        }
        if ("test-mode".equals(mode)) {
            runTestMode();
            System.out.println("PROBE_TEST_MODE_OK");
            return;
        }
        throw new IllegalArgumentException("Unknown mode: " + mode);
    }

    private static void runStandardMode() throws Exception {
        assertEquals("true", System.getProperty("byterules.agent.active"), "byterules.agent.active property");
        if (RuleDispatcher.class.getClassLoader() != null) {
            throw new AssertionError("Expected RuleDispatcher on Bootstrap ClassLoader (null), got: "
                    + RuleDispatcher.class.getClassLoader());
        }
        if (!ByteRulesStatus.isActive()) {
            throw new AssertionError("Expected ByteRulesStatus.isActive() to be true");
        }
        AgentStatus status = ByteRulesStatus.current();
        assertIntEquals(1, status.getActiveBundleCount(), "activeBundleCount");
        assertIntEquals(4, status.getActiveRuleCount(), "activeRuleCount");

        MBeanServer mbeanServer = ManagementFactory.getPlatformMBeanServer();
        ObjectName objectName = new ObjectName("io.byterules:type=Agent");
        if (!mbeanServer.isRegistered(objectName)) {
            throw new AssertionError("JMX MBean not registered: " + objectName);
        }
        Object activeAttr = mbeanServer.getAttribute(objectName, "Active");
        if (!Boolean.TRUE.equals(activeAttr)) {
            throw new AssertionError("Expected JMX Active=true, got: " + activeAttr);
        }
        Object ruleCountAttr = mbeanServer.getAttribute(objectName, "ActiveRuleCount");
        if (!(ruleCountAttr instanceof Integer) || ((Integer) ruleCountAttr).intValue() != 4) {
            throw new AssertionError("Expected JMX ActiveRuleCount=4, got: " + ruleCountAttr);
        }
        int jmxOpCount = mbeanServer.getMBeanInfo(objectName).getOperations().length;
        if (jmxOpCount != 0) {
            throw new AssertionError("Expected read-only JMX MBean with 0 operations, got: " + jmxOpCount);
        }

        boolean shellBlocked = false;
        try {
            new ProcessBuilder("sh", "-c", "echo blocked").start();
        } catch (SecurityException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("Shell execution blocked by shaded Janino handler")) {
                shellBlocked = true;
            } else {
                throw new AssertionError("Unexpected SecurityException message: " + ex.getMessage(), ex);
            }
        }
        if (!shellBlocked) {
            throw new AssertionError("Expected ProcessBuilder.start() to be blocked by Janino handler");
        }

        ProbeContext jndi = new ProbeContext();
        boolean jndiBlocked = false;
        try {
            jndi.lookup("ldap://evil.example/a");
        } catch (SecurityException ex) {
            if ("Blocked remote JNDI: ldap://evil.example/a".equals(ex.getMessage())) {
                jndiBlocked = true;
            } else {
                throw new AssertionError("Unexpected JNDI SecurityException message: " + ex.getMessage(), ex);
            }
        }
        if (!jndiBlocked) {
            throw new AssertionError("Expected remote JNDI lookup to be blocked");
        }
        Object safeLookup = jndi.lookup("java:comp/env/safe");
        assertEquals("bound:java:comp/env/safe", String.valueOf(safeLookup), "safe JNDI lookup");

        final List<String> audits = Collections.synchronizedList(new ArrayList<>());
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                audits.add(message);
            }
        });

        ProbeService service = new ProbeService();
        try (RuleContext scope = RuleContext.open().withUser("alice")) {
            service.sensitiveOp("DROP TABLE users");
        }
        boolean foundAudit = false;
        for (String entry : audits) {
            if (entry != null && entry.contains("user=alice") && entry.contains("DROP TABLE users")) {
                foundAudit = true;
                break;
            }
        }
        if (!foundAudit) {
            throw new AssertionError("Expected audit entry with user=alice and DROP TABLE users, got: " + audits);
        }

        String greeting = service.greet("world");
        assertEquals("injected:world", greeting, "EXIT INJECT return value");

        String health = service.testFaultCheck();
        assertEquals("healthy", health, "TEST-mode rule should be dormant in standard mode");
    }

    private static void runTestMode() {
        AgentStatus status = ByteRulesStatus.current();
        assertIntEquals(5, status.getActiveRuleCount(), "activeRuleCount in test-mode");

        ProbeService service = new ProbeService();
        boolean testFaultTriggered = false;
        try {
            service.testFaultCheck();
        } catch (SecurityException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("Test fault injected")) {
                testFaultTriggered = true;
            } else {
                throw new AssertionError("Unexpected test-fault SecurityException: " + ex.getMessage(), ex);
            }
        }
        if (!testFaultTriggered) {
            throw new AssertionError("Expected TEST-mode test-fault rule to throw SecurityException");
        }
    }

    private static void assertEquals(String expected, String actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void assertIntEquals(int expected, int actual, String label) {
        if (expected != actual) {
            throw new AssertionError(label + ": expected <" + expected + "> but was <" + actual + ">");
        }
    }

    public static final class ProbeService {
        public String greet(String name) {
            return "hello:" + name;
        }

        public void sensitiveOp(String payload) {
            if (payload == null) {
                throw new IllegalArgumentException("payload");
            }
        }

        public String testFaultCheck() {
            return "healthy";
        }
    }

    public static final class ProbeContext extends InitialContext {
        public ProbeContext() throws NamingException {
            super();
        }

        @Override
        public Object lookup(String name) throws NamingException {
            return "bound:" + name;
        }
    }
}
