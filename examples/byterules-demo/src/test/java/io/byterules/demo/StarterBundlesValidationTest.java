package io.byterules.demo;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleSet;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.demo.service.CustomerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StarterBundlesValidationTest {

    @AfterEach
    void resetAuditSink() {
        RuleDispatcher.setAuditSink(null);
    }

    @Test
    void starterBundlesLoadAndCompileInSecurityAndTestModes() {
        Path bundlesDir = resolveBundlesDir();
        BundleLoader loader = new BundleLoader();
        BundleSet prodBundleSet = loader.loadBundles(java.util.Collections.singletonList(bundlesDir), false);
        assertEquals(3, prodBundleSet.size());
        assertEquals(5, prodBundleSet.getRules().size());

        RuleSetCompiler compiler = new RuleSetCompiler();
        CompiledRuleSet prodCompiled = compiler.compile(
                bundlesDir,
                StarterBundlesValidationTest.class.getClassLoader(),
                false);
        assertEquals(3, prodCompiled.getBundleCount());
        assertEquals(5, prodCompiled.size());
        assertFalse(prodCompiled.findById("io.byterules.demo.test-rules:inject-service-timeout").isPresent());

        CompiledRuleSet testCompiled = compiler.compile(
                bundlesDir,
                StarterBundlesValidationTest.class.getClassLoader(),
                true);
        assertEquals(3, testCompiled.getBundleCount());
        assertEquals(6, testCompiled.size());
        assertTrue(testCompiled.findById("io.byterules.demo.test-rules:inject-service-timeout").isPresent());
    }

    @Test
    void compiledHandlersEnforceSecurityPoliciesAndExitRedaction() throws Throwable {
        Path bundlesDir = resolveBundlesDir();
        RuleSetCompiler compiler = new RuleSetCompiler();
        CompiledRuleSet ruleSet = compiler.compile(
                bundlesDir,
                StarterBundlesValidationTest.class.getClassLoader(),
                true);

        final List<String> audits = new ArrayList<>();
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                audits.add(message);
            }
        });

        // 1. block-shell-exec
        CompiledRule shellRule = ruleSet.findById("io.byterules.demo.jvm-security:block-shell-exec").orElse(null);
        assertNotNull(shellRule);
        ProcessBuilder blockedPb = new ProcessBuilder("sh", "-c", "id");
        InvocationContext blockedShellCtx = new InvocationContext(
                "java.lang.ProcessBuilder.start()",
                blockedPb,
                new Object[0]);
        assertThrows(SecurityException.class, () -> RuleDispatcher.invokeEnter(shellRule.getHandler(), blockedShellCtx));

        ProcessBuilder allowedPb = new ProcessBuilder("echo", "hello");
        InvocationContext allowedShellCtx = new InvocationContext(
                "java.lang.ProcessBuilder.start()",
                allowedPb,
                new Object[0]);
        RuleDispatcher.invokeEnter(shellRule.getHandler(), allowedShellCtx);

        // 2. block-remote-jndi
        CompiledRule jndiRule = ruleSet.findById("io.byterules.demo.jvm-security:block-remote-jndi").orElse(null);
        assertNotNull(jndiRule);
        InvocationContext blockedJndiCtx = new InvocationContext(
                "javax.naming.Context.lookup(String)",
                new Object(),
                new Object[]{"ldap://evil.example/a"});
        assertThrows(SecurityException.class, () -> RuleDispatcher.invokeEnter(jndiRule.getHandler(), blockedJndiCtx));

        InvocationContext allowedJndiCtx = new InvocationContext(
                "javax.naming.Context.lookup(String)",
                new Object(),
                new Object[]{"java:comp/env/demo"});
        RuleDispatcher.invokeEnter(jndiRule.getHandler(), allowedJndiCtx);

        // 3. audit-suspicious-sql
        audits.clear();
        CompiledRule sqlRule = ruleSet.findById("io.byterules.demo.jvm-security:audit-suspicious-sql").orElse(null);
        assertNotNull(sqlRule);
        try (RuleContext rc = RuleContext.open().withUser("alice")) {
            InvocationContext safeSqlCtx = new InvocationContext(
                    "java.sql.Statement.executeQuery(String)",
                    new Object(),
                    new Object[]{"SELECT * FROM CUSTOMERS WHERE username = 'alice'"});
            RuleDispatcher.invokeEnter(sqlRule.getHandler(), safeSqlCtx);
            assertTrue(audits.isEmpty());

            InvocationContext sqliCtx = new InvocationContext(
                    "java.sql.Statement.executeQuery(String)",
                    new Object(),
                    new Object[]{"SELECT * FROM CUSTOMERS WHERE username = '' OR 1=1 --'"});
            RuleDispatcher.invokeEnter(sqlRule.getHandler(), sqliCtx);
            assertEquals(1, audits.size());
            assertTrue(audits.get(0).contains("alice"));
            assertTrue(audits.get(0).contains("OR 1=1"));

            assertTrue(sqlRule.getDefinition().getTarget().matchesMethod("execute"));
            assertTrue(sqlRule.getDefinition().getTarget().matchesMethod("executeQuery"));
            assertTrue(sqlRule.getDefinition().getTarget().matchesMethod("executeUpdate"));
        }

        // 4. block-unapproved-transfer
        CompiledRule transferRule = ruleSet.findById("io.byterules.demo.app-policies:block-unapproved-transfer").orElse(null);
        assertNotNull(transferRule);
        try (RuleContext rc = RuleContext.open().withUser("alice").with("role", "USER")) {
            InvocationContext highUserCtx = new InvocationContext(
                    "io.byterules.demo.service.PaymentService.transfer(double,String)",
                    new Object(),
                    new Object[]{2500.0, "acme-corp"});
            assertThrows(SecurityException.class, () -> RuleDispatcher.invokeEnter(transferRule.getHandler(), highUserCtx));

            InvocationContext lowUserCtx = new InvocationContext(
                    "io.byterules.demo.service.PaymentService.transfer(double,String)",
                    new Object(),
                    new Object[]{500.0, "acme-corp"});
            RuleDispatcher.invokeEnter(transferRule.getHandler(), lowUserCtx);
        }
        try (RuleContext rc = RuleContext.open().withUser("bob").with("role", "ADMIN")) {
            InvocationContext highAdminCtx = new InvocationContext(
                    "io.byterules.demo.service.PaymentService.transfer(double,String)",
                    new Object(),
                    new Object[]{2500.0, "acme-corp"});
            RuleDispatcher.invokeEnter(transferRule.getHandler(), highAdminCtx);
        }

        // 5. redact-pii-on-exit
        CompiledRule redactRule = ruleSet.findById("io.byterules.demo.app-policies:redact-pii-on-exit").orElse(null);
        assertNotNull(redactRule);
        assertTrue(redactRule.getDefinition().getTarget().matchesClassName(CustomerService.class.getName()));
        assertFalse(redactRule.getDefinition().getTarget().matchesClassName("ioXbyterulesXdemoXserviceXCustomerService"));
        assertFalse(redactRule.getDefinition().getTarget().matchesClassName("io.byterules.other.CustomerService"));
        Map<String, String> profile = new LinkedHashMap<>();
        profile.put("id", "cust-1001");
        profile.put("ssn", "123-45-6789");
        CustomerService customerService = new CustomerService();
        InvocationContext exitCtx = new InvocationContext(
                "io.byterules.demo.service.CustomerService.getCustomerProfile(String)",
                customerService,
                new Object[]{"cust-1001"},
                profile,
                null);
        List<RuleHandler> resolvedHandlers = ruleSet.getRegistry().resolveHandlers(
                "io.byterules.demo.service.CustomerService#getCustomerProfile(java.lang.String)",
                CustomerService.class,
                customerService);
        assertEquals(1, resolvedHandlers.size());
        assertEquals("io.byterules.demo.app-policies:redact-pii-on-exit", resolvedHandlers.get(0).metadata().getQualifiedId());
        RuleDispatcher.invokeExit(resolvedHandlers.get(0), exitCtx);
        assertTrue(exitCtx.isReturnValueOverridden());
        @SuppressWarnings("unchecked")
        Map<String, String> redacted = (Map<String, String>) exitCtx.returnValue();
        assertEquals("***-**-6789", redacted.get("ssn"));

        // 6. inject-service-timeout
        CompiledRule testRule = ruleSet.findById("io.byterules.demo.test-rules:inject-service-timeout").orElse(null);
        assertNotNull(testRule);
        InvocationContext testCtx = new InvocationContext(
                "io.byterules.demo.service.PaymentService.checkGatewayHealth()",
                new Object(),
                new Object[0]);
        assertThrows(IllegalStateException.class, () -> RuleDispatcher.invokeEnter(testRule.getHandler(), testCtx));
    }

    private static Path resolveBundlesDir() {
        Path direct = Paths.get("bundles");
        if (Files.isDirectory(direct)) {
            return direct.toAbsolutePath().normalize();
        }
        Path repoRelative = Paths.get("examples", "byterules-demo", "bundles");
        if (Files.isDirectory(repoRelative)) {
            return repoRelative.toAbsolutePath().normalize();
        }
        throw new IllegalStateException("Could not locate examples/byterules-demo/bundles");
    }
}
