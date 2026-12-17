package io.byterules.agent.compiler;

import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import org.apache.commons.jexl3.JexlContext;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.JexlException;
import org.apache.commons.jexl3.JexlExpression;
import org.apache.commons.jexl3.JexlScript;
import org.apache.commons.jexl3.MapContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public final class JexlRuleHandler implements RuleHandler {

    private final RuleDefinition rule;
    private final JexlExpression expression;
    private final JexlScript script;

    private JexlRuleHandler(RuleDefinition rule, JexlExpression expression, JexlScript script) {
        this.rule = Objects.requireNonNull(rule, "rule must not be null");
        this.expression = expression;
        this.script = script;
    }

    public static JexlRuleHandler compile(RuleDefinition rule, JexlEngine engine) {
        if (rule == null) {
            throw new RuleCompilationException("RuleDefinition must not be null");
        }
        if (engine == null) {
            throw new RuleCompilationException("JexlEngine must not be null");
        }
        HandlerSource source = rule.getHandlerSource();
        if (source.getType() == HandlerSourceType.JEXL_EXPR) {
            try {
                JexlExpression expr = engine.createExpression(source.getRawValue());
                return new JexlRuleHandler(rule, expr, null);
            } catch (JexlException e) {
                throw new RuleCompilationException(
                        "Failed to compile JEXL expression for rule '" + rule.getId() + "': " + e.getMessage(),
                        e);
            }
        }
        if (source.getType() == HandlerSourceType.JEXL_SCRIPT) {
            Path scriptPath = source.getResolvedPath();
            if (scriptPath == null) {
                throw new RuleCompilationException(
                        "Rule '" + rule.getId() + "' has no resolved path for script: " + source.getRawValue());
            }
            Path normalized = scriptPath.toAbsolutePath().normalize();
            if (!Files.exists(normalized) || !Files.isRegularFile(normalized)) {
                throw new RuleCompilationException(
                        "JEXL script file does not exist for rule '" + rule.getId() + "': " + normalized);
            }
            final String scriptText;
            try {
                byte[] bytes = Files.readAllBytes(normalized);
                scriptText = new String(bytes, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new RuleCompilationException(
                        "Failed to read JEXL script file '" + normalized + "' for rule '" + rule.getId() + "'",
                        e);
            }
            try {
                JexlScript compiledScript = engine.createScript(scriptText);
                return new JexlRuleHandler(rule, null, compiledScript);
            } catch (JexlException e) {
                throw new RuleCompilationException(
                        "Failed to compile JEXL script '" + normalized + "' for rule '"
                                + rule.getId() + "': " + e.getMessage(),
                        e);
            }
        }
        throw new RuleCompilationException(
                "Rule '" + rule.getId() + "' is not a JEXL handler: " + source.getType());
    }

    @Override
    public void onEnter(InvocationContext ctx) throws Throwable {
        if (rule.getWhen().isEntry()) {
            evaluateAndEnforce(ctx);
        }
    }

    @Override
    public void onExit(InvocationContext ctx) throws Throwable {
        if (rule.getWhen().isExit()) {
            evaluateAndEnforce(ctx);
        }
    }

    private void evaluateAndEnforce(InvocationContext ctx) {
        JexlContext jexlContext = createContext(ctx);
        final Object result;
        if (expression != null) {
            result = expression.evaluate(jexlContext);
        } else {
            result = script.execute(jexlContext);
        }

        RuleAction action = rule.getAction();
        if (action == RuleAction.INJECT) {
            return;
        }
        if (!isTruthy(result)) {
            return;
        }

        String message = rule.getEffectiveMessage();
        if (action == RuleAction.LOG) {
            ctx.audit(message);
        } else if (action == RuleAction.BLOCK) {
            ctx.audit(message);
            throw new SecurityException(message);
        }
    }

    private static JexlContext createContext(InvocationContext ctx) {
        MapContext context = new MapContext();
        context.set("ctx", ctx);
        context.set("self", ctx.self());
        context.set("args", ctx.args());
        context.set("signature", ctx.signature());
        context.set("returnValue", ctx.returnValue());
        context.set("thrown", ctx.thrown());
        context.set("user", ctx.currentUser());
        context.set("ruleContext", ctx.ruleContext());
        return context;
    }

    private static boolean isTruthy(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue();
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue() != 0.0d;
        }
        if (value instanceof String) {
            return !((String) value).isEmpty();
        }
        return true;
    }
}
