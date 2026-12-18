package com.custom.handlers;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
public class AuditGuard implements RuleHandler {
    public void onEnter(InvocationContext ctx) {
        ctx.audit(String.valueOf(ctx.signature()));
    }
    public void onExit(InvocationContext ctx) {
        ctx.audit(String.valueOf(ctx.returnValue()));
    }
}