package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleMetadata;
import io.byterules.bootstrap.helpers.ReflectHelpers;

import java.util.Collection;

/**
 * Reflectively captures Spring Security 7 {@code Authentication} principal and authorities into
 * {@link RuleContext} without compile-time Spring Security dependencies.
 */
public final class SpringSecurityPrincipalHandler extends AbstractRuleHandler {

    /** {@link RuleContext} key identifying which source populated the principal. */
    public static final String KEY_PRINCIPAL_SOURCE = "principal.source";
    /** {@link RuleContext} key storing the authentication flag. */
    public static final String KEY_PRINCIPAL_AUTHENTICATED = "principal.authenticated";
    /** {@link RuleContext} key storing comma-separated granted authorities. */
    public static final String KEY_PRINCIPAL_AUTHORITIES = "principal.authorities";
    /** Principal source label recorded when populated from Spring Security. */
    public static final String SOURCE_SPRING_SECURITY = "spring-security";

    private static final String CLEAR_RULE_ID = "clear-spring-security-principal";

    /** {@inheritDoc} */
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
        Object nameObj = ReflectHelpers.invokePublicNoArg(authentication, "getName");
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

        Object authenticatedObj = ReflectHelpers.invokePublicNoArg(authentication, "isAuthenticated");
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

    /** Clears Spring Security principal and authority attributes from {@code rc}. */
    public static void clearPrincipal(RuleContext rc) {
        if (rc == null) {
            return;
        }
        rc.setUser(null);
        rc.remove(KEY_PRINCIPAL_SOURCE);
        rc.remove(KEY_PRINCIPAL_AUTHENTICATED);
        rc.remove(KEY_PRINCIPAL_AUTHORITIES);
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
        Object authoritiesObj = ReflectHelpers.invokePublicNoArg(authentication, "getAuthorities");
        if (!(authoritiesObj instanceof Collection)) {
            return null;
        }
        Collection<?> authorities = (Collection<?>) authoritiesObj;
        StringBuilder sb = new StringBuilder();
        for (Object item : authorities) {
            if (item == null) {
                continue;
            }
            Object authorityName = ReflectHelpers.invokePublicNoArg(item, "getAuthority");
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
