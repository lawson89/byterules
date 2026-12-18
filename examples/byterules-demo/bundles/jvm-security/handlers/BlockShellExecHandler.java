import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleMetadata;
import io.byterules.bootstrap.helpers.ProcessHelpers;

import java.util.List;

public final class BlockShellExecHandler extends AbstractRuleHandler {

    public BlockShellExecHandler() {
    }

    public BlockShellExecHandler(RuleMetadata metadata) {
        super(metadata);
    }

    @Override
    public void onEnter(InvocationContext ctx) {
        List<String> command = ProcessHelpers.command(ctx.self(), ctx.args());
        if (command.isEmpty()) {
            return;
        }
        Object rawExecutable = command.get(0);
        if (ProcessHelpers.isShell(rawExecutable)) {
            block(ctx, "Blocked shell execution '" + rawExecutable + "' by user '" + ctx.currentUser() + "'");
        }
    }
}
