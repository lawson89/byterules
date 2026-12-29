package io.byterules.packs.springboot4jdbc;

import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleMetadata;

/**
 * Records prepared and callable statement SQL templates returned by
 * Connection.prepareStatement / Connection.prepareCall into JdbcSqlCache.
 */
public final class CapturePreparedSqlHandler extends AbstractRuleHandler {

    public CapturePreparedSqlHandler() {
        super();
    }

    public CapturePreparedSqlHandler(RuleMetadata metadata) {
        super(metadata);
    }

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
