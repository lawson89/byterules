package io.byterules.agent.packs;

import io.byterules.agent.cli.BundleValidator;
import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.AuditEvent;
import io.byterules.bootstrap.AuditSink;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleDispatcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.Principal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringBoot4JdbcRulePackTest {

    private static final String BUNDLE_ID = "io.byterules.packs.spring-boot-4-jdbc";
    private static final String GLOBAL_CACHE_KEY = "io.byterules.packs.spring-boot-4-jdbc.sqlCache";

    @AfterEach
    void tearDown() {
        RuleDispatcher.setAuditSink(null);
        RuleContext.current().clear();
        RuleContext.global().remove(GLOBAL_CACHE_KEY);
    }

    @Test
    void bundleLoadsCompilesAndValidatesAllSixRules() {
        Path bundleDir = resolveBundleDir();

        BundleLoader loader = new BundleLoader();
        RuleBundle bundle = loader.loadBundle(bundleDir, false);
        assertEquals(BUNDLE_ID, bundle.getMetadata().getId());
        assertTrue(bundle.getMetadata().isEnabled());
        assertEquals(6, bundle.getRules().size());

        RuleSetCompiler compiler = new RuleSetCompiler();
        CompiledRuleSet compiled = compiler.compile(
                bundleDir,
                SpringBoot4JdbcRulePackTest.class.getClassLoader(),
                false);
        assertEquals(1, compiled.getBundleCount());
        assertEquals(6, compiled.size());

        BundleValidator validator = new BundleValidator();
        BundleValidator.ValidationResult validation = validator.validate(
                Collections.singletonList(bundleDir),
                false);
        assertEquals(1, validation.getEnabledBundleCount());
        assertEquals(6, validation.getTotalCompiledRules());

        assertRuleTarget(
                compiled,
                "capture-spring-security-principal",
                "org.springframework.security.core.context.SecurityContext",
                RuleWhen.ENTRY,
                "setAuthentication");
        assertRuleTarget(
                compiled,
                "clear-spring-security-principal",
                "org.springframework.security.core.context.SecurityContextHolderStrategy",
                RuleWhen.ENTRY,
                "clearContext");
        assertRuleTarget(
                compiled,
                "capture-servlet-request-context",
                "org.springframework.web.servlet.FrameworkServlet",
                RuleWhen.BOTH,
                "processRequest");
        assertRuleTarget(
                compiled,
                "capture-prepared-sql",
                "java.sql.Connection",
                RuleWhen.EXIT,
                "prepareStatement",
                "prepareCall");
        assertRuleTarget(
                compiled,
                "audit-jdbc-execution",
                "java.sql.Statement",
                RuleWhen.BOTH,
                "execute",
                "executeQuery",
                "executeUpdate",
                "executeBatch",
                "executeLargeBatch",
                "executeLargeUpdate",
                "addBatch");
        assertRuleTarget(
                compiled,
                "audit-jdbc-transactions",
                "java.sql.Connection",
                RuleWhen.BOTH,
                "commit",
                "rollback");
    }

    @Test
    void springSecurityPrincipalHandlerExtractsAndClearsPrincipal() throws Throwable {
        CompiledRuleSet compiled = compileBundle();
        CompiledRule captureRule = requireRule(compiled, "capture-spring-security-principal");
        CompiledRule clearRule = requireRule(compiled, "clear-spring-security-principal");

        // Package-private implementation behind a public interface simulates anonymous/inner auth types.
        StubAuthentication auth = new StubAuthenticationImpl(
                "alice@example.com",
                true,
                Arrays.<StubGrantedAuthority>asList(
                        new StubGrantedAuthorityImpl("ROLE_USER"),
                        new StubGrantedAuthorityImpl("ROLE_ADMIN")));

        InvocationContext setCtx = new InvocationContext(
                "org.springframework.security.core.context.SecurityContext#setAuthentication(org.springframework.security.core.Authentication)",
                new Object(),
                new Object[]{auth});
        RuleDispatcher.invokeEnter(captureRule.getHandler(), setCtx);

        RuleContext rc = RuleContext.current();
        assertEquals("alice@example.com", rc.getUser());
        assertEquals("spring-security", rc.get("principal.source"));
        assertEquals(Boolean.TRUE, rc.get("principal.authenticated"));
        assertEquals("ROLE_USER,ROLE_ADMIN", rc.get("principal.authorities"));

        // Null authentication clears principal state.
        InvocationContext nullAuthCtx = new InvocationContext(
                "org.springframework.security.core.context.SecurityContext#setAuthentication(org.springframework.security.core.Authentication)",
                new Object(),
                new Object[]{null});
        RuleDispatcher.invokeEnter(captureRule.getHandler(), nullAuthCtx);
        assertNull(rc.getUser());
        assertNull(rc.get("principal.source"));
        assertNull(rc.get("principal.authenticated"));
        assertNull(rc.get("principal.authorities"));

        // Repopulate then clear via SecurityContextHolderStrategy.clearContext.
        RuleDispatcher.invokeEnter(captureRule.getHandler(), setCtx);
        assertEquals("alice@example.com", rc.getUser());

        InvocationContext clearCtx = new InvocationContext(
                "org.springframework.security.core.context.SecurityContextHolderStrategy#clearContext()",
                new Object(),
                new Object[0]);
        RuleDispatcher.invokeEnter(clearRule.getHandler(), clearCtx);
        assertNull(rc.getUser());
        assertNull(rc.get("principal.source"));
        assertNull(rc.get("principal.authenticated"));
        assertNull(rc.get("principal.authorities"));
    }

    @Test
    void servletRequestHandlerCapturesMetadataPreservesSpringUserAndCleansUpOnOutermostExit() throws Throwable {
        CompiledRuleSet compiled = compileBundle();
        CompiledRule servletRule = requireRule(compiled, "capture-servlet-request-context");

        StubHttpRequest request = new StubHttpRequest(
                "POST",
                "/api/orders",
                "198.51.100.42",
                new StubPrincipal("servlet-user"),
                "remote-fallback");

        InvocationContext outerCtx = new InvocationContext(
                "org.springframework.web.servlet.FrameworkServlet#processRequest(jakarta.servlet.http.HttpServletRequest,jakarta.servlet.http.HttpServletResponse)",
                new Object(),
                new Object[]{request, new Object()});
        InvocationContext innerCtx = new InvocationContext(
                "org.springframework.web.servlet.FrameworkServlet#processRequest(jakarta.servlet.http.HttpServletRequest,jakarta.servlet.http.HttpServletResponse)",
                new Object(),
                new Object[]{new StubHttpRequest("GET", "/internal/forward", "10.0.0.1", null, null), new Object()});

        RuleDispatcher.invokeEnter(servletRule.getHandler(), outerCtx);
        RuleContext rc = RuleContext.current();
        assertEquals("POST", rc.get("http.method"));
        assertEquals("/api/orders", rc.get("http.uri"));
        assertEquals("198.51.100.42", rc.get("http.clientIp"));
        assertEquals("servlet-user", rc.getUser());
        assertEquals("jakarta-servlet", rc.get("principal.source"));

        // Nested processRequest must not clobber outer metadata or clear on inner EXIT.
        RuleDispatcher.invokeEnter(servletRule.getHandler(), innerCtx);
        assertEquals("POST", rc.get("http.method"));
        assertEquals("/api/orders", rc.get("http.uri"));
        RuleDispatcher.invokeExit(servletRule.getHandler(), innerCtx);
        assertEquals("POST", rc.get("http.method"));
        assertEquals("servlet-user", rc.getUser());

        // Outermost EXIT cleans everything up.
        RuleDispatcher.invokeExit(servletRule.getHandler(), outerCtx);
        assertNull(rc.get("http.method"));
        assertNull(rc.get("http.uri"));
        assertNull(rc.get("http.clientIp"));
        assertNull(rc.get("http.depth"));
        assertNull(rc.getUser());
        assertNull(rc.get("principal.source"));

        // Fallback to remoteUser when getUserPrincipal() is null.
        StubHttpRequest remoteUserReq = new StubHttpRequest("GET", "/health", "127.0.0.1", null, "remote-only");
        InvocationContext remoteCtx = new InvocationContext(
                "org.springframework.web.servlet.FrameworkServlet#processRequest(jakarta.servlet.http.HttpServletRequest,jakarta.servlet.http.HttpServletResponse)",
                new Object(),
                new Object[]{remoteUserReq, new Object()});
        RuleDispatcher.invokeEnter(servletRule.getHandler(), remoteCtx);
        assertEquals("remote-only", rc.getUser());
        assertEquals("jakarta-servlet", rc.get("principal.source"));
        RuleDispatcher.invokeExit(servletRule.getHandler(), remoteCtx);

        // Preserve existing Spring Security user when present before FrameworkServlet.processRequest.
        rc.setUser("spring-admin");
        rc.put("principal.source", "spring-security");
        RuleDispatcher.invokeEnter(servletRule.getHandler(), outerCtx);
        assertEquals("spring-admin", rc.getUser());
        assertEquals("spring-security", rc.get("principal.source"));
        RuleDispatcher.invokeExit(servletRule.getHandler(), outerCtx);
        assertNull(rc.getUser());
    }

    @Test
    void jdbcExecutionAuditsPreparedDirectSuspiciousAndDeduplicatesWrappers() throws Throwable {
        CompiledRuleSet compiled = compileBundle();
        CompiledRule captureSqlRule = requireRule(compiled, "capture-prepared-sql");
        CompiledRule execRule = requireRule(compiled, "audit-jdbc-execution");

        final List<AuditEvent> events = new ArrayList<>();
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                // Unused in structured event path.
            }

            @Override
            public void audit(AuditEvent event) {
                events.add(event);
            }
        });

        Connection conn = createStubConnection("public", "appdb");
        PreparedStatement proxyPs = createStubPreparedStatement(conn);
        PreparedStatement driverPs = createStubPreparedStatement(conn);
        Statement stmt = createStubStatement(conn);

        RuleContext rc = RuleContext.current();
        rc.setUser("alice");
        rc.put("principal.authorities", "ROLE_ANALYST");
        rc.put("http.method", "GET");
        rc.put("http.uri", "/api/customers");
        rc.put("http.clientIp", "203.0.113.10");

        // 1. Correlate prepareStatement SQL -> 0-arg PreparedStatement.executeQuery()
        String preparedSql = "SELECT id, email\nFROM customers\tWHERE tenant_id = ?";
        InvocationContext prepCtx = new InvocationContext(
                "java.sql.Connection#prepareStatement(java.lang.String)",
                conn,
                new Object[]{preparedSql},
                proxyPs,
                null);
        RuleDispatcher.invokeExit(captureSqlRule.getHandler(), prepCtx);

        // Nested HikariCP proxy -> driver PreparedStatement execution emits exactly one audit event.
        InvocationContext proxyExecCtx = new InvocationContext(
                "java.sql.PreparedStatement#executeQuery()",
                proxyPs,
                new Object[0]);
        InvocationContext driverExecCtx = new InvocationContext(
                "java.sql.PreparedStatement#executeQuery()",
                driverPs,
                new Object[0]);

        RuleDispatcher.invokeEnter(execRule.getHandler(), proxyExecCtx);
        RuleDispatcher.invokeEnter(execRule.getHandler(), driverExecCtx);
        RuleDispatcher.invokeExit(execRule.getHandler(), driverExecCtx);
        RuleDispatcher.invokeExit(execRule.getHandler(), proxyExecCtx);

        assertEquals(1, events.size());
        AuditEvent prepEvent = events.get(0);
        assertEquals("alice", prepEvent.getUser());
        assertTrue(prepEvent.getMessage().contains("op=executeQuery"));
        assertTrue(prepEvent.getMessage().contains("prepared=true"));
        assertTrue(prepEvent.getMessage().contains("write=false"));
        assertTrue(prepEvent.getMessage().contains("schema=public"));
        assertTrue(prepEvent.getMessage().contains("catalog=appdb"));
        assertTrue(prepEvent.getMessage().contains("http.method=GET"));
        assertTrue(prepEvent.getMessage().contains("http.uri=/api/customers"));
        assertTrue(prepEvent.getMessage().contains("http.clientIp=203.0.113.10"));
        assertTrue(prepEvent.getMessage().contains("authorities=ROLE_ANALYST"));
        assertTrue(prepEvent.getMessage().contains("sql=SELECT id, email FROM customers WHERE tenant_id = ?"));
        assertNull(rc.get("jdbc.depth"));

        // 2. Direct Statement.executeUpdate(sql) with write=true
        events.clear();
        InvocationContext updateCtx = new InvocationContext(
                "java.sql.Statement#executeUpdate(java.lang.String)",
                stmt,
                new Object[]{"UPDATE customers SET active = false WHERE id = 42"});
        RuleDispatcher.invokeEnter(execRule.getHandler(), updateCtx);
        RuleDispatcher.invokeExit(execRule.getHandler(), updateCtx);

        assertEquals(1, events.size());
        assertTrue(events.get(0).getMessage().contains("op=executeUpdate"));
        assertTrue(events.get(0).getMessage().contains("prepared=false"));
        assertTrue(events.get(0).getMessage().contains("write=true"));
        assertFalse(events.get(0).getMessage().contains("suspicious=true"));

        // 3. Suspicious SQL injection pattern flagged
        events.clear();
        InvocationContext sqliCtx = new InvocationContext(
                "java.sql.Statement#executeQuery(java.lang.String)",
                stmt,
                new Object[]{"SELECT * FROM users WHERE name = '' OR 1=1 --'"});
        RuleDispatcher.invokeEnter(execRule.getHandler(), sqliCtx);
        RuleDispatcher.invokeExit(execRule.getHandler(), sqliCtx);

        assertEquals(1, events.size());
        assertTrue(events.get(0).getMessage().contains("suspicious=true"));
        assertEquals("alice", events.get(0).getUser());

        // 4. Batch operation with no SQL argument reports <batch>
        events.clear();
        InvocationContext batchCtx = new InvocationContext(
                "java.sql.Statement#executeBatch()",
                stmt,
                new Object[0]);
        RuleDispatcher.invokeEnter(execRule.getHandler(), batchCtx);
        RuleDispatcher.invokeExit(execRule.getHandler(), batchCtx);

        assertEquals(1, events.size());
        assertTrue(events.get(0).getMessage().contains("sql=<batch>"));
    }

    @Test
    void jdbcTransactionHandlerAuditsCommitRollbackSavepointAndDeduplicatesWrappers() throws Throwable {
        CompiledRuleSet compiled = compileBundle();
        CompiledRule txRule = requireRule(compiled, "audit-jdbc-transactions");

        final List<AuditEvent> events = new ArrayList<>();
        RuleDispatcher.setAuditSink(new AuditSink() {
            @Override
            public void audit(String message) {
                // Unused in structured event path.
            }

            @Override
            public void audit(AuditEvent event) {
                events.add(event);
            }
        });

        Connection proxyConn = createStubConnection("sales", "ordersdb");
        Connection driverConn = createStubConnection("sales", "ordersdb");
        RuleContext rc = RuleContext.current();
        rc.setUser("bob");
        rc.put("http.method", "POST");
        rc.put("http.uri", "/api/checkout");

        // Deduplicated commit across proxy -> driver Connection.
        InvocationContext proxyCommit = new InvocationContext(
                "java.sql.Connection#commit()",
                proxyConn,
                new Object[0]);
        InvocationContext driverCommit = new InvocationContext(
                "java.sql.Connection#commit()",
                driverConn,
                new Object[0]);

        RuleDispatcher.invokeEnter(txRule.getHandler(), proxyCommit);
        RuleDispatcher.invokeEnter(txRule.getHandler(), driverCommit);
        RuleDispatcher.invokeExit(txRule.getHandler(), driverCommit);
        RuleDispatcher.invokeExit(txRule.getHandler(), proxyCommit);

        assertEquals(1, events.size());
        assertEquals("bob", events.get(0).getUser());
        assertTrue(events.get(0).getMessage().contains("op=commit"));
        assertTrue(events.get(0).getMessage().contains("schema=sales"));
        assertTrue(events.get(0).getMessage().contains("catalog=ordersdb"));
        assertTrue(events.get(0).getMessage().contains("http.method=POST"));
        assertTrue(events.get(0).getMessage().contains("http.uri=/api/checkout"));
        assertNull(rc.get("jdbc.tx.depth"));

        // Rollback with savepoint overload.
        events.clear();
        Savepoint sp = createStubSavepoint();
        InvocationContext rollbackCtx = new InvocationContext(
                "java.sql.Connection#rollback(java.sql.Savepoint)",
                proxyConn,
                new Object[]{sp});
        RuleDispatcher.invokeEnter(txRule.getHandler(), rollbackCtx);
        RuleDispatcher.invokeExit(txRule.getHandler(), rollbackCtx);

        assertEquals(1, events.size());
        assertEquals("bob", events.get(0).getUser());
        assertTrue(events.get(0).getMessage().contains("op=rollback"));
        assertTrue(events.get(0).getMessage().contains("savepoint=true"));
    }

    private static CompiledRuleSet compileBundle() {
        RuleSetCompiler compiler = new RuleSetCompiler();
        return compiler.compile(
                resolveBundleDir(),
                SpringBoot4JdbcRulePackTest.class.getClassLoader(),
                false);
    }

    private static CompiledRule requireRule(CompiledRuleSet compiled, String ruleId) {
        String qualifiedId = BUNDLE_ID + ":" + ruleId;
        CompiledRule rule = compiled.findById(qualifiedId).orElse(null);
        assertNotNull(rule, "Expected rule " + qualifiedId);
        return rule;
    }

    private static void assertRuleTarget(
            CompiledRuleSet compiled,
            String ruleId,
            String expectedSupertype,
            RuleWhen expectedWhen,
            String... expectedMethods) {
        CompiledRule rule = requireRule(compiled, ruleId);
        TargetMatcherSpec target = rule.getDefinition().getTarget();
        assertEquals(expectedSupertype, target.getSupertype());
        assertEquals(expectedWhen, rule.getDefinition().getWhen());
        for (String method : expectedMethods) {
            assertTrue(target.matchesMethod(method), "Expected " + ruleId + " to match method " + method);
        }
    }

    private static Path resolveBundleDir() {
        Path repoRelative = Paths.get("bundles", "spring-boot-4-jdbc-audit");
        if (Files.isDirectory(repoRelative)) {
            return repoRelative.toAbsolutePath().normalize();
        }
        Path moduleRelative = Paths.get("..", "bundles", "spring-boot-4-jdbc-audit");
        if (Files.isDirectory(moduleRelative)) {
            return moduleRelative.toAbsolutePath().normalize();
        }
        throw new IllegalStateException("Could not locate bundles/spring-boot-4-jdbc-audit");
    }

    private static Connection createStubConnection(final String schema, final String catalog) {
        return (Connection) Proxy.newProxyInstance(
                SpringBoot4JdbcRulePackTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        String name = method.getName();
                        if ("getSchema".equals(name)) {
                            return schema;
                        }
                        if ("getCatalog".equals(name)) {
                            return catalog;
                        }
                        if ("toString".equals(name)) {
                            return "StubConnection(" + schema + "." + catalog + ")";
                        }
                        return null;
                    }
                });
    }

    private static Statement createStubStatement(final Connection conn) {
        return (Statement) Proxy.newProxyInstance(
                SpringBoot4JdbcRulePackTest.class.getClassLoader(),
                new Class<?>[]{Statement.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("getConnection".equals(method.getName())) {
                            return conn;
                        }
                        if ("hashCode".equals(method.getName())) {
                            return Integer.valueOf(System.identityHashCode(proxy));
                        }
                        if ("equals".equals(method.getName())) {
                            return Boolean.valueOf(proxy == args[0]);
                        }
                        if ("toString".equals(method.getName())) {
                            return "StubStatement";
                        }
                        return null;
                    }
                });
    }

    private static PreparedStatement createStubPreparedStatement(final Connection conn) {
        return (PreparedStatement) Proxy.newProxyInstance(
                SpringBoot4JdbcRulePackTest.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("getConnection".equals(method.getName())) {
                            return conn;
                        }
                        if ("hashCode".equals(method.getName())) {
                            return Integer.valueOf(System.identityHashCode(proxy));
                        }
                        if ("equals".equals(method.getName())) {
                            return Boolean.valueOf(proxy == args[0]);
                        }
                        if ("toString".equals(method.getName())) {
                            return "StubPreparedStatement";
                        }
                        return null;
                    }
                });
    }

    private static Savepoint createStubSavepoint() {
        return (Savepoint) Proxy.newProxyInstance(
                SpringBoot4JdbcRulePackTest.class.getClassLoader(),
                new Class<?>[]{Savepoint.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("getSavepointId".equals(method.getName())) {
                            return Integer.valueOf(1);
                        }
                        if ("getSavepointName".equals(method.getName())) {
                            return "sp1";
                        }
                        return null;
                    }
                });
    }

    public interface StubAuthentication {
        String getName();

        boolean isAuthenticated();

        List<StubGrantedAuthority> getAuthorities();
    }

    private static final class StubAuthenticationImpl implements StubAuthentication {
        private final String name;
        private final boolean authenticated;
        private final List<StubGrantedAuthority> authorities;

        StubAuthenticationImpl(String name, boolean authenticated, List<StubGrantedAuthority> authorities) {
            this.name = name;
            this.authenticated = authenticated;
            this.authorities = authorities;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public boolean isAuthenticated() {
            return authenticated;
        }

        @Override
        public List<StubGrantedAuthority> getAuthorities() {
            return authorities;
        }
    }

    public interface StubGrantedAuthority {
        String getAuthority();
    }

    private static final class StubGrantedAuthorityImpl implements StubGrantedAuthority {
        private final String authority;

        StubGrantedAuthorityImpl(String authority) {
            this.authority = authority;
        }

        @Override
        public String getAuthority() {
            return authority;
        }
    }

    private static final class StubPrincipal implements Principal {
        private final String name;

        StubPrincipal(String name) {
            this.name = name;
        }

        @Override
        public String getName() {
            return name;
        }
    }

    public static final class StubHttpRequest {
        private final String method;
        private final String requestUri;
        private final String remoteAddr;
        private final Principal userPrincipal;
        private final String remoteUser;

        public StubHttpRequest(
                String method,
                String requestUri,
                String remoteAddr,
                Principal userPrincipal,
                String remoteUser) {
            this.method = method;
            this.requestUri = requestUri;
            this.remoteAddr = remoteAddr;
            this.userPrincipal = userPrincipal;
            this.remoteUser = remoteUser;
        }

        public String getMethod() {
            return method;
        }

        public String getRequestURI() {
            return requestUri;
        }

        public String getRemoteAddr() {
            return remoteAddr;
        }

        public Principal getUserPrincipal() {
            return userPrincipal;
        }

        public String getRemoteUser() {
            return remoteUser;
        }
    }
}
