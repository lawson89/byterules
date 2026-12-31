package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleMetadata;
import io.byterules.bootstrap.helpers.ReflectHelpers;

import java.util.Collection;

/**
 * Reflectively captures Spring Security 7 Authentication details into RuleContext
 * without compile-time Spring Security dependencies.
 */
public final class SpringSecurityPrincipalHandler extends AbstractRuleHandler {

    public static final String KEY_PRINCIPAL_SOURCE = "principal.source";
    public static final String KEY_PRINCIPAL_AUTHENTICATED = "principal.authenticated";
    public static final String KEY_PRINCIPAL_AUTHORITIES = "principal.authorities";
    public static final String SOURCE_SPRING_SECURITY = "spring-security";

    private static final String CLEAR_RULE_ID = "clear-spring-security-principal";

    @Override
    public void onEnter(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        if (isClearInvocation(ctx)) {
            clearPrincipal(rc);
            return;
        }
        Object authentication = argOrNull(ctx, 0);
        if (authentication == null) {
            clearPrincipal(rc);
            return;
        }
        Object nameObj = invokePublicNoArg(authentication, "getName");
        if (nameObj instanceof String) {
            String name = ((String) nameObj).trim();
            if (!name.isEmpty()) {
                rc.setUser(name);
            } else {
                rc.setUser(null);
            }
        } else {
            rc.setUser(null);
        }

        Object authenticatedObj = invokePublicNoArg(authentication, "isAuthenticated");
        if (authenticatedObj instanceof Boolean) {
            rc.put(KEY_PRINCIPAL_AUTHENTICATED, authenticatedObj);
        } else {
            rc.remove(KEY_PRINCIPAL_AUTHENTICATED);
        }

        String authorities = extractAuthorities(authentication);
        if (authorities != null && !authorities.isEmpty()) {
            rc.put(KEY_PRINCIPAL_AUTHORITIES, authorities);
        } else {
            rc.remove(KEY_PRINCIPAL_AUTHORITIES);
        }

        rc.put(KEY_PRINCIPAL_SOURCE, SOURCE_SPRING_SECURITY);
    }

    public static void clearPrincipal(RuleContext rc) {
        if (rc == null) {
            return;
        }
        rc.setUser(null);
        rc.remove(KEY_PRINCIPAL_SOURCE);
        rc.remove(KEY_PRINCIPAL_AUTHENTICATED);
        rc.remove(KEY_PRINCIPAL_AUTHORITIES);
    }

    public static Object invokePublicNoArg(Object target, String methodName) {
        return ReflectHelpers.invokePublicNoArg(target, methodName);
    }

    private boolean isClearInvocation(InvocationContext ctx) {
        RuleMetadata rule = ctx.rule();
        if (rule != null && CLEAR_RULE_ID.equals(rule.getRuleId())) {
            return true;
        }
        String signature = ctx.signature();
        if (signature != null && signature.indexOf("clearContext") >= 0) {
            return true;
        }
        return false;
    }

    private static String extractAuthorities(Object authentication) {
        Object authoritiesObj = invokePublicNoArg(authentication, "getAuthorities");
        if (!(authoritiesObj instanceof Collection)) {
            return null;
        }
        Collection<?> authorities = (Collection<?>) authoritiesObj;
        StringBuilder sb = new StringBuilder();
        for (Object item : authorities) {
            if (item == null) {
                continue;
            }
            Object authorityName = invokePublicNoArg(item, "getAuthority");
            String text;
            if (authorityName != null) {
                text = String.valueOf(authorityName).trim();
            } else {
                text = String.valueOf(item).trim();
            }
            if (text.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(text);
        }
        return sb.toString();
    }
}
