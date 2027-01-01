package io.byterules.bundles.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;

/**
 * Records prepared and callable statement SQL templates returned by
 * {@code Connection.prepareStatement} / {@code Connection.prepareCall} into {@link JdbcSqlCache}.
 */
public final class CapturePreparedSqlHandler extends AbstractRuleHandler {

    /** {@inheritDoc} */
    @Override
    public void onExit(InvocationContext ctx) {
        if (ctx == null || ctx.thrown() != null) {
            return;
        }
        Object statement = ctx.returnValue();
        if (statement == null) {
            return;
        }
        Object sqlArg = argOrNull(ctx, 0);
        if (sqlArg instanceof String) {
            JdbcSqlCache.put(statement, (String) sqlArg);
        }
    }
}
