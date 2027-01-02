package io.byterules.demo.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleContext;
import io.byterules.demo.audit.AuditLogBuffer;
import io.byterules.demo.bundle.BundleDescriptor;
import io.byterules.demo.bundle.BundleManager;
import io.byterules.demo.service.CommandService;
import io.byterules.demo.service.CustomerService;
import io.byterules.demo.service.JndiLookupService;
import io.byterules.demo.service.PaymentService;
import io.byterules.demo.service.ServiceOutcome;
import io.byterules.demo.service.SqlQueryService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Loopback HTTP server exposing interactive endpoints for exercising ByteRules security and test
 * rules via HTMX.
 */
public final class DemoServer implements AutoCloseable {

    private static final String HTMX_RESOURCE =
            "META-INF/resources/webjars/htmx.org/2.0.11/dist/htmx.min.js";
    private static final String CSS_RESOURCE = "static/demo.css";
    /** System property enabling {@code TEST} mode rules in the demo server and startup banner. */
    public static final String TEST_MODE_PROPERTY = "byterules.test.enabled";

    private final HttpServer server;
    private final ExecutorService executor;
    private final BundleManager bundleManager;
    private final AuditLogBuffer auditBuffer;
    private final CommandService commandService;
    private final SqlQueryService sqlQueryService;
    private final JndiLookupService jndiLookupService;
    private final PaymentService paymentService;
    private final CustomerService customerService;
    private final HtmlRenderer renderer;
    private final byte[] htmxBytes;
    private final byte[] cssBytes;

    /**
     * Creates a loopback-bound demo HTTP server.
     *
     * @param port port to bind ({@code 0} selects an ephemeral port)
     * @param bundleManager manager for toggling demo bundles and triggering reloads
     * @param auditBuffer in-memory audit event buffer displayed on the dashboard
     * @throws IOException if binding the HTTP server or loading static assets fails
     */
    public DemoServer(
            int port,
            BundleManager bundleManager,
            AuditLogBuffer auditBuffer) throws IOException {
        this.bundleManager = Objects.requireNonNull(bundleManager, "bundleManager must not be null");
        this.auditBuffer = Objects.requireNonNull(auditBuffer, "auditBuffer must not be null");
        this.commandService = new CommandService();
        this.sqlQueryService = new SqlQueryService();
        this.jndiLookupService = new JndiLookupService();
        this.paymentService = new PaymentService();
        this.customerService = new CustomerService();
        this.renderer = new HtmlRenderer();
        this.htmxBytes = loadResourceBytes(HTMX_RESOURCE);
        this.cssBytes = loadResourceBytes(CSS_RESOURCE);

        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        final AtomicInteger threadCounter = new AtomicInteger(1);
        this.executor = Executors.newFixedThreadPool(8, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "byterules-demo-http-" + threadCounter.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            }
        });
        this.server.setExecutor(this.executor);
        registerRoutes();
    }

    /** Starts serving HTTP requests on the loopback interface. */
    public void start() {
        server.start();
    }

    /** Returns the bound socket address of the HTTP server. */
    public InetSocketAddress getAddress() {
        return server.getAddress();
    }

    /** Returns the bound TCP port of the HTTP server. */
    public int getPort() {
        return server.getAddress().getPort();
    }

    /** {@inheritDoc} */
    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void registerRoutes() {
        server.createContext("/", exchange -> handleGet(exchange, this::handleDashboard));
        server.createContext("/static/htmx.min.js", exchange -> handleGet(exchange, this::handleHtmxAsset));
        server.createContext("/static/demo.css", exchange -> handleGet(exchange, this::handleCssAsset));
        server.createContext("/partials/status", exchange -> handleGet(exchange, this::handleStatusPartial));
        server.createContext("/partials/audit", exchange -> handleGet(exchange, this::handleAuditPartial));

        server.createContext("/api/bundles/toggle", exchange -> handlePost(exchange, this::handleBundleToggle));
        server.createContext("/api/audit/clear", exchange -> handlePost(exchange, this::handleAuditClear));
        server.createContext("/api/command", exchange -> handlePost(exchange, this::handleCommand));
        server.createContext("/api/sql", exchange -> handlePost(exchange, this::handleSql));
        server.createContext("/api/jndi", exchange -> handlePost(exchange, this::handleJndi));
        server.createContext("/api/transfer", exchange -> handlePost(exchange, this::handleTransfer));
        server.createContext("/api/customer", exchange -> handlePost(exchange, this::handleCustomer));
        server.createContext("/api/test-rule", exchange -> handlePost(exchange, this::handleTestRule));
    }

    private void handleDashboard(HttpExchange exchange) throws IOException {
        if (!"/".equals(exchange.getRequestURI().getPath())) {
            sendText(exchange, 404, "text/plain; charset=utf-8", "Not Found");
            return;
        }
        String html = renderer.renderDashboard(
                ByteRulesStatus.current(),
                isTestModeEnabled(),
                bundleManager.listBundles(),
                auditBuffer.getRecentEntries(),
                null);
        sendText(exchange, 200, "text/html; charset=utf-8", html);
    }

    private void handleHtmxAsset(HttpExchange exchange) throws IOException {
        if (htmxBytes.length == 0) {
            sendText(exchange, 404, "text/plain; charset=utf-8", "htmx.min.js not found on classpath");
            return;
        }
        sendBytes(exchange, 200, "application/javascript; charset=utf-8", htmxBytes);
    }

    private void handleCssAsset(HttpExchange exchange) throws IOException {
        if (cssBytes.length == 0) {
            sendText(exchange, 404, "text/plain; charset=utf-8", "demo.css not found on classpath");
            return;
        }
        sendBytes(exchange, 200, "text/css; charset=utf-8", cssBytes);
    }

    private void handleStatusPartial(HttpExchange exchange) throws IOException {
        String html = renderer.renderStatusPanel(
                ByteRulesStatus.current(),
                isTestModeEnabled(),
                bundleManager.listBundles(),
                null);
        sendText(exchange, 200, "text/html; charset=utf-8", html);
    }

    private void handleAuditPartial(HttpExchange exchange) throws IOException {
        String html = renderer.renderAuditPanel(auditBuffer.getRecentEntries());
        sendText(exchange, 200, "text/html; charset=utf-8", html);
    }

    private void handleBundleToggle(HttpExchange exchange, Map<String, String> params) throws IOException {
        String bundleDir = params.get("bundle");
        String feedback;
        try {
            BundleDescriptor updated = bundleManager.toggleBundle(bundleDir);
            String state;
            if (updated.isEnabled()) {
                state = "enabled";
            } else {
                state = "disabled";
            }
            feedback = "Updated " + updated.getDirectoryName() + "/bundle.toml (enabled = " + updated.isEnabled()
                    + ") and touched .reload to trigger agent hot-reload when reload=watch is active.";
            auditBuffer.audit("[DEMO] Toggled bundle '" + updated.getDirectoryName() + "' -> " + state);
        } catch (RuntimeException e) {
            feedback = "Failed to toggle bundle: " + e.getMessage();
        }
        String html = renderer.renderStatusPanel(
                ByteRulesStatus.current(),
                isTestModeEnabled(),
                bundleManager.listBundles(),
                feedback);
        sendText(exchange, 200, "text/html; charset=utf-8", html);
    }

    private void handleAuditClear(HttpExchange exchange, Map<String, String> params) throws IOException {
        auditBuffer.clear();
        String html = renderer.renderAuditPanel(auditBuffer.getRecentEntries());
        sendText(exchange, 200, "text/html; charset=utf-8", html);
    }

    private void handleCommand(HttpExchange exchange, Map<String, String> params) throws IOException {
        try (RuleContext ctx = openPrincipalContext(params)) {
            ServiceOutcome outcome = commandService.execute(params.get("command"));
            sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(outcome));
        }
    }

    private void handleSql(HttpExchange exchange, Map<String, String> params) throws IOException {
        try (RuleContext ctx = openPrincipalContext(params)) {
            ServiceOutcome outcome = sqlQueryService.findCustomersByUsername(params.get("username"));
            sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(outcome));
        }
    }

    private void handleJndi(HttpExchange exchange, Map<String, String> params) throws IOException {
        try (RuleContext ctx = openPrincipalContext(params)) {
            ServiceOutcome outcome = jndiLookupService.lookup(params.get("name"));
            sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(outcome));
        }
    }

    private void handleTransfer(HttpExchange exchange, Map<String, String> params) throws IOException {
        String principal = params.get("principal");
        String user = "alice";
        String role = "USER";
        if (principal != null && principal.contains(":")) {
            int idx = principal.indexOf(':');
            user = principal.substring(0, idx);
            role = principal.substring(idx + 1);
        }
        String amountStr = params.get("amount");
        String recipient = params.get("recipient");
        double amount;
        try {
            if (amountStr == null || amountStr.trim().isEmpty()) {
                amount = 0.0;
            } else {
                amount = Double.parseDouble(amountStr.trim());
            }
        } catch (NumberFormatException nfe) {
            ServiceOutcome badAmount = new ServiceOutcome(
                    ServiceOutcome.Status.ERROR,
                    "Invalid amount",
                    "Please provide a numeric transfer amount.",
                    "");
            sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(badAmount));
            return;
        }

        ServiceOutcome outcome;
        try (RuleContext ctx = RuleContext.open().withUser(user).with("role", role)) {
            String result = paymentService.transfer(amount, recipient);
            outcome = new ServiceOutcome(
                    ServiceOutcome.Status.ALLOWED,
                    "Transfer completed",
                    "Principal: " + user + " (role=" + role + ")",
                    result);
        } catch (SecurityException se) {
            outcome = new ServiceOutcome(
                    ServiceOutcome.Status.BLOCKED,
                    "Blocked by ByteRules",
                    se.getMessage(),
                    "Principal: " + user + " (role=" + role + "), amount=" + amount);
        }
        sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(outcome));
    }

    private void handleCustomer(HttpExchange exchange, Map<String, String> params) throws IOException {
        String customerId = params.get("customerId");
        ServiceOutcome outcome;
        try (RuleContext ctx = openPrincipalContext(params)) {
            Map<String, String> profile = customerService.getCustomerProfile(customerId);
            StringBuilder formatted = new StringBuilder();
            for (Map.Entry<String, String> entry : profile.entrySet()) {
                formatted.append(entry.getKey()).append(": ").append(entry.getValue()).append('\n');
            }
            outcome = new ServiceOutcome(
                    ServiceOutcome.Status.ALLOWED,
                    "Customer profile retrieved",
                    "Inspect SSN field to see EXIT return-value redaction when app-policies is active.",
                    formatted.toString().trim());
        } catch (SecurityException se) {
            outcome = new ServiceOutcome(
                    ServiceOutcome.Status.BLOCKED,
                    "Blocked by ByteRules",
                    se.getMessage(),
                    "");
        }
        sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(outcome));
    }

    private void handleTestRule(HttpExchange exchange, Map<String, String> params) throws IOException {
        ServiceOutcome outcome;
        try (RuleContext ctx = openPrincipalContext(params)) {
            String health = paymentService.checkGatewayHealth();
            outcome = new ServiceOutcome(
                    ServiceOutcome.Status.ALLOWED,
                    "Gateway healthy",
                    "TEST mode is dormant or test-rules bundle is disabled.",
                    health);
        } catch (IllegalStateException ise) {
            outcome = new ServiceOutcome(
                    ServiceOutcome.Status.FAULT,
                    "Test rule fault injected",
                    ise.getMessage(),
                    "Rule inject-service-timeout triggered in TEST mode.");
        }
        sendText(exchange, 200, "text/html; charset=utf-8", renderer.renderOutcome(outcome));
    }

    private static RuleContext openPrincipalContext(Map<String, String> params) {
        String user = params.get("user");
        if (user == null || user.trim().isEmpty()) {
            user = "demo-user";
        }
        String role = params.get("role");
        if (role == null || role.trim().isEmpty()) {
            role = "USER";
        }
        return RuleContext.open().withUser(user.trim()).with("role", role.trim());
    }

    /**
     * Returns {@code true} when {@link #TEST_MODE_PROPERTY} is set to {@code true}.
     *
     * @return whether {@code TEST} mode rules are enabled
     */
    public static boolean isTestModeEnabled() {
        return Boolean.parseBoolean(System.getProperty(TEST_MODE_PROPERTY, "false"));
    }

    private void handleGet(HttpExchange exchange, ExchangeHandler handler) throws IOException {
        try {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendText(exchange, 405, "text/plain; charset=utf-8", "Method Not Allowed");
                return;
            }
            handler.handle(exchange);
        } catch (Exception e) {
            sendText(exchange, 500, "text/plain; charset=utf-8", "Internal Server Error: " + e.getMessage());
        }
    }

    private void handlePost(HttpExchange exchange, FormHandler handler) throws IOException {
        try {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendText(exchange, 405, "text/plain; charset=utf-8", "Method Not Allowed");
                return;
            }
            String body = readBody(exchange.getRequestBody());
            Map<String, String> params = parseForm(body);
            handler.handle(exchange, params);
        } catch (Exception e) {
            sendText(exchange, 500, "text/plain; charset=utf-8", "Internal Server Error: " + e.getMessage());
        }
    }

    private static String readBody(InputStream input) throws IOException {
        return new String(readAllBytes(input), StandardCharsets.UTF_8);
    }

    private static byte[] readAllBytes(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = input.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    static Map<String, String> parseForm(String body) {
        Map<String, String> params = new LinkedHashMap<>();
        if (body == null || body.isEmpty()) {
            return params;
        }
        String[] pairs = body.split("&");
        for (String pair : pairs) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String key;
            String value;
            if (eq >= 0) {
                key = urlDecode(pair.substring(0, eq));
                value = urlDecode(pair.substring(eq + 1));
            } else {
                key = urlDecode(pair);
                value = "";
            }
            params.put(key, value);
        }
        return params;
    }

    private static String urlDecode(String value) {
        if (value == null) {
            return "";
        }
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException ignored) {
            return value;
        }
    }

    private static void sendText(HttpExchange exchange, int status, String contentType, String text)
            throws IOException {
        sendBytes(exchange, status, contentType, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(HttpExchange exchange, int status, String contentType, byte[] bytes)
            throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", contentType);
        headers.set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static byte[] loadResourceBytes(String resourcePath) throws IOException {
        ClassLoader cl = DemoServer.class.getClassLoader();
        try (InputStream is = cl.getResourceAsStream(resourcePath)) {
            if (is == null) {
                return new byte[0];
            }
            return readAllBytes(is);
        }
    }

    @FunctionalInterface
    private interface ExchangeHandler {
        void handle(HttpExchange exchange) throws IOException;
    }

    @FunctionalInterface
    private interface FormHandler {
        void handle(HttpExchange exchange, Map<String, String> params) throws IOException;
    }
}
