package io.byterules.packs.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.RuleMetadata;
import io.byterules.bootstrap.helpers.JdbcHelpers;

/**
 * Audits JDBC Connection transaction boundaries (commit / rollback) with
 * schema/catalog, HTTP context, principal authorities, and proxy-wrapper
 * deduplication.
 */
public final class AuditJdbcTransactionHandler extends AbstractRuleHandler {

    public static final String KEY_JDBC_TX_DEPTH = "jdbc.tx.depth";

    public AuditJdbcTransactionHandler() {
        super();
    }

    public AuditJdbcTransactionHandler(RuleMetadata metadata) {
        super(metadata);
    }

    @Override
    public void onEnter(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = readDepth(rc);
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
        appendIfNonBlank(msg, "schema", schema);
        appendIfNonBlank(msg, "catalog", catalog);
        appendIfNonBlank(msg, "http.method", readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_METHOD));
        appendIfNonBlank(msg, "http.uri", readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_URI));
        appendIfNonBlank(msg, "authorities", readStringAttr(rc, SpringSecurityPrincipalHandler.KEY_PRINCIPAL_AUTHORITIES));

        audit(ctx, msg.toString());
    }

    @Override
    public void onExit(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = readDepth(rc);
        if (depth <= 1) {
            rc.remove(KEY_JDBC_TX_DEPTH);
        } else {
            rc.put(KEY_JDBC_TX_DEPTH, Integer.valueOf(depth - 1));
        }
    }

    private static int readDepth(RuleContext rc) {
        Object value = rc.get(KEY_JDBC_TX_DEPTH);
        if (value instanceof Integer) {
            return ((Integer) value).intValue();
        }
        return 0;
    }

    private static String readStringAttr(RuleContext rc, String key) {
        Object value = rc.get(key);
        if (value instanceof String) {
            return (String) value;
        }
        return null;
    }

    private static void appendIfNonBlank(StringBuilder sb, String key, String value) {
        if (value != null && !value.trim().isEmpty()) {
            sb.append(' ').append(key).append('=').append(value.trim());
        }
    }
}
