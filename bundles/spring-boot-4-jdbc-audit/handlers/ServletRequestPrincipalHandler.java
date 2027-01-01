package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.helpers.HttpHelpers;
import io.byterules.bootstrap.helpers.ReflectHelpers;

/**
 * Captures Jakarta Servlet HTTP request metadata and fallback principal from
 * FrameworkServlet.processRequest and cleans up RuleContext on the outermost EXIT.
 */
public final class ServletRequestPrincipalHandler extends AbstractRuleHandler {

    public static final String KEY_HTTP_METHOD = "http.method";
    public static final String KEY_HTTP_URI = "http.uri";
    public static final String KEY_HTTP_CLIENT_IP = "http.clientIp";
    public static final String KEY_HTTP_DEPTH = "http.depth";
    public static final String SOURCE_JAKARTA_SERVLET = "jakarta-servlet";

    @Override
    public void onEnter(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = JdbcSqlCache.readDepth(rc, KEY_HTTP_DEPTH);
        rc.put(KEY_HTTP_DEPTH, Integer.valueOf(depth + 1));
        if (depth > 0) {
            return;
        }

        Object request = argOrNull(ctx, 0);
        if (request == null) {
            return;
        }

        putIfNonBlank(rc, KEY_HTTP_METHOD, HttpHelpers.method(request));
        putIfNonBlank(rc, KEY_HTTP_URI, HttpHelpers.uri(request));
        putIfNonBlank(rc, KEY_HTTP_CLIENT_IP, HttpHelpers.clientIp(request));

        if (rc.getUser() == null || rc.getUser().trim().isEmpty()) {
            String fallbackUser = extractServletUser(request);
            if (fallbackUser != null) {
                rc.setUser(fallbackUser);
                rc.put(SpringSecurityPrincipalHandler.KEY_PRINCIPAL_SOURCE, SOURCE_JAKARTA_SERVLET);
            }
        }
    }

    @Override
    public void onExit(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = JdbcSqlCache.readDepth(rc, KEY_HTTP_DEPTH);
        if (depth <= 1) {
            rc.remove(KEY_HTTP_DEPTH);
            rc.remove(KEY_HTTP_METHOD);
            rc.remove(KEY_HTTP_URI);
            rc.remove(KEY_HTTP_CLIENT_IP);
            SpringSecurityPrincipalHandler.clearPrincipal(rc);
        } else {
            rc.put(KEY_HTTP_DEPTH, Integer.valueOf(depth - 1));
        }
    }

    private static String extractServletUser(Object request) {
        Object principal = ReflectHelpers.invokePublicNoArg(request, "getUserPrincipal");
        if (principal != null) {
            Object nameObj = ReflectHelpers.invokePublicNoArg(principal, "getName");
            if (nameObj instanceof String) {
                String name = ((String) nameObj).trim();
                if (!name.isEmpty()) {
                    return name;
                }
            }
        }
        Object remoteUserObj = ReflectHelpers.invokePublicNoArg(request, "getRemoteUser");
        if (remoteUserObj instanceof String) {
            String remoteUser = ((String) remoteUserObj).trim();
            if (!remoteUser.isEmpty()) {
                return remoteUser;
            }
        }
        return null;
    }

    private static void putIfNonBlank(RuleContext rc, String key, String value) {
        if (value != null && !value.trim().isEmpty()) {
            rc.put(key, value.trim());
        }
    }
}
