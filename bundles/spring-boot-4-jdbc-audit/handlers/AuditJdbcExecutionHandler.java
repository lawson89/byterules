package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleContext;
import io.byterules.bootstrap.helpers.JdbcHelpers;

import java.sql.Connection;
import java.sql.Statement;

/**
 * Audits all JDBC Statement/PreparedStatement/CallableStatement executions with
 * principal, HTTP metadata, SQL correlation, write/injection flags, schema/catalog,
 * and reentrancy-depth deduplication across HikariCP/driver wrappers.
 */
public final class AuditJdbcExecutionHandler extends AbstractRuleHandler {

    /** {@link RuleContext} key tracking nested JDBC execution depth on the current thread. */
    public static final String KEY_JDBC_DEPTH = "jdbc.depth";
    private static final int MAX_LOGGED_SQL_LENGTH = 2000;

    /** {@inheritDoc} */
    @Override
    public void onEnter(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = JdbcSqlCache.readDepth(rc, KEY_JDBC_DEPTH);
        rc.put(KEY_JDBC_DEPTH, Integer.valueOf(depth + 1));
        if (depth > 0) {
            return;
        }

        Object self = ctx.self();
        String op = JdbcSqlCache.extractOperationName(ctx.signature(), "execute");
        String sql = resolveSql(ctx, self);
        boolean prepared = JdbcHelpers.isPrepared(self);
        boolean write = JdbcHelpers.isWriteQuery(sql);
        boolean suspicious = JdbcHelpers.hasInjectionPattern(sql);

        Connection connection = resolveConnection(self);
        String schema = JdbcHelpers.schema(connection);
        String catalog = JdbcHelpers.catalog(connection);

        StringBuilder msg = new StringBuilder();
        msg.append("op=").append(op);
        msg.append(" prepared=").append(prepared);
        msg.append(" write=").append(write);
        if (suspicious) {
            msg.append(" suspicious=true");
        }
        JdbcSqlCache.appendIfNonBlank(msg, "schema", schema);
        JdbcSqlCache.appendIfNonBlank(msg, "catalog", catalog);
        JdbcSqlCache.appendIfNonBlank(msg, "http.method", JdbcSqlCache.readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_METHOD));
        JdbcSqlCache.appendIfNonBlank(msg, "http.uri", JdbcSqlCache.readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_URI));
        JdbcSqlCache.appendIfNonBlank(msg, "http.clientIp", JdbcSqlCache.readStringAttr(rc, ServletRequestPrincipalHandler.KEY_HTTP_CLIENT_IP));
        JdbcSqlCache.appendIfNonBlank(msg, "authorities", JdbcSqlCache.readStringAttr(rc, SpringSecurityPrincipalHandler.KEY_PRINCIPAL_AUTHORITIES));

        String formattedSql;
        if (sql != null && !sql.trim().isEmpty()) {
            formattedSql = JdbcSqlCache.formatSingleLineSql(sql, MAX_LOGGED_SQL_LENGTH);
        } else if (op.indexOf("Batch") >= 0) {
            formattedSql = "<batch>";
        } else {
            formattedSql = "<unknown>";
        }
        msg.append(" sql=").append(formattedSql);

        audit(ctx, msg.toString());
    }

    /** {@inheritDoc} */
    @Override
    public void onExit(InvocationContext ctx) {
        if (ctx == null) {
            return;
        }
        RuleContext rc = ctx.ruleContext();
        int depth = JdbcSqlCache.readDepth(rc, KEY_JDBC_DEPTH);
        if (depth <= 1) {
            rc.remove(KEY_JDBC_DEPTH);
        } else {
            rc.put(KEY_JDBC_DEPTH, Integer.valueOf(depth - 1));
        }
    }

    private static String resolveSql(InvocationContext ctx, Object self) {
        Object firstArg = ctx.argOrNull(0);
        if (firstArg instanceof String) {
            String direct = ((String) firstArg).trim();
            if (!direct.isEmpty()) {
                return direct;
            }
        }
        String cached = JdbcSqlCache.get(self);
        if (cached != null && !cached.trim().isEmpty()) {
            return cached;
        }
        return JdbcHelpers.extractSql(self, ctx.args());
    }

    private static Connection resolveConnection(Object self) {
        if (!(self instanceof Statement)) {
            return null;
        }
        try {
            return ((Statement) self).getConnection();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
