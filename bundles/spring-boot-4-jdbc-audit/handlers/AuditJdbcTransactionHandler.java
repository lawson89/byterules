package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.helpers.JdbcHelpers;

/**
 * Audits JDBC Connection transaction boundaries ({@code commit}, {@code rollback}, etc.) with
 * schema/catalog, HTTP context, principal authorities, and proxy-wrapper deduplication.
 */
public final class AuditJdbcTransactionHandler extends AbstractRuleHandler {

    /** {@link RuleContext} key tracking nested JDBC transaction depth on the current thread. */
    public static final String KEY_JDBC_TX_DEPTH = "jdbc.tx.depth";

    /** {@inheritDoc} */
    @Override
    public void onEnter(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = JdbcSqlCache.readDepth(rc, KEY_JDBC_TX_DEPTH);
        rc.put(KEY_JDBC_TX_DEPTH, Integer.valueOf(depth + 1));
        if (depth > 0) {
            return;
        }

        String op = JdbcSqlCache.extractOperationName(ctx.signature(), "commit");
        Object connection = ctx.self();
        String schema = JdbcHelpers.schema(connection);
        String catalog = JdbcHelpers.catalog(connection);

        StringBuilder msg = new StringBuilder();
        msg.append("op=").append(op);
        if (ctx.argCount() > 0 && "rollback".equals(op)) {
            msg.append(" savepoint=true");
        }
        JdbcSqlCache.appendIfNonBlank(msg, "schema", schema);
        JdbcSqlCache.appendIfNonBlank(msg, "catalog", catalog);
        JdbcSqlCache.appendIfNonBlank(msg, "http.method", JdbcSqlCache.readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_METHOD));
        JdbcSqlCache.appendIfNonBlank(msg, "http.uri", JdbcSqlCache.readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_URI));
        JdbcSqlCache.appendIfNonBlank(msg, "authorities", JdbcSqlCache.readStringAttr(rc, SpringSecurityPrincipalHandler.KEY_PRINCIPAL_AUTHORITIES));

        audit(ctx, msg.toString());
    }

    /** {@inheritDoc} */
    @Override
    public void onExit(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = JdbcSqlCache.readDepth(rc, KEY_JDBC_TX_DEPTH);
        if (depth <= 1) {
            rc.remove(KEY_JDBC_TX_DEPTH);
        } else {
            rc.put(KEY_JDBC_TX_DEPTH, Integer.valueOf(depth - 1));
        }
    }
}
