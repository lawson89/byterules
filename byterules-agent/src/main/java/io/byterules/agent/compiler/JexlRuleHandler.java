package io.byterules.agent.compiler;

import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleFiles;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleBlockedException;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;
import org.apache.commons.jexl3.JexlArithmetic;
import org.apache.commons.jexl3.JexlContext;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.JexlException;
import org.apache.commons.jexl3.JexlExpression;
import org.apache.commons.jexl3.JexlScript;

import java.nio.file.Path;
import java.util.Objects;

public final class JexlRuleHandler implements RuleHandler {

    private final RuleDefinition rule;
    private final RuleMetadata ruleMetadata;
    private final JexlArithmetic arithmetic;
    private final JexlExpression expression;
    private final JexlScript script;

    private JexlRuleHandler(
            RuleDefinition rule,
            JexlArithmetic arithmetic,
            JexlExpression expression,
            JexlScript script) {
        this.rule = Objects.requireNonNull(rule, "rule must not be null");
        this.ruleMetadata = new RuleMetadata(
                rule.getBundleId(),
                rule.getId(),
                rule.getAction().name(),
                rule.getMessage());
        this.arithmetic = Objects.requireNonNull(arithmetic, "arithmetic must not be null");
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
                return new JexlRuleHandler(rule, engine.getArithmetic(), expr, null);
            } catch (JexlException e) {
                throw new RuleCompilationException(
                        "Failed to compile JEXL expression for rule '" + rule.getQualifiedId() + "': " + e.getMessage(),
                        e);
            }
        }
        if (source.getType() == HandlerSourceType.JEXL_SCRIPT) {
            Path scriptPath = source.getResolvedPath();
            if (scriptPath == null) {
                throw new RuleCompilationException(
                        "Rule '" + rule.getQualifiedId() + "' has no resolved path for script: " + source.getRawValue());
            }
            Path normalized = scriptPath.toAbsolutePath().normalize();
            String scriptText = RuleFiles.readUtf8File(
                    normalized,
                    "JEXL script file for rule '" + rule.getQualifiedId() + "'",
                    RuleCompilationException::new);
            try {
                JexlScript compiledScript = engine.createScript(scriptText);
                return new JexlRuleHandler(rule, engine.getArithmetic(), null, compiledScript);
            } catch (JexlException e) {
                throw new RuleCompilationException(
                        "Failed to compile JEXL script '" + normalized + "' for rule '"
                                + rule.getQualifiedId() + "': " + e.getMessage(),
                        e);
            }
        }
        throw new RuleCompilationException(
                "Rule '" + rule.getQualifiedId() + "' is not a JEXL handler: " + source.getType());
    }

    @Override
    public RuleMetadata metadata() {
        return ruleMetadata;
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
        boolean restoreRule = ctx.rule() == null;
        RuleMetadata previousRule = null;
        if (restoreRule) {
            previousRule = ctx.setCurrentRule(ruleMetadata);
        }
        try {
            JexlContext jexlContext = new InvocationJexlContext(ctx);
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
            String message = resolveViolationMessage(result);
            if (message == null) {
                return;
            }

            if (action == RuleAction.AUDIT) {
                ctx.audit(message);
            } else if (action == RuleAction.BLOCK) {
                ctx.audit(message);
                throw new RuleBlockedException(rule.getBundleId(), rule.getId(), message);
            }
        } finally {
            if (restoreRule) {
                ctx.setCurrentRule(previousRule);
            }
        }
    }

    private String resolveViolationMessage(Object result) {
        if (result instanceof String) {
            String customMessage = (String) result;
            if (customMessage.trim().isEmpty()) {
                return null;
            }
            return customMessage;
        }
        if (!arithmetic.toBoolean(result)) {
            return null;
        }
        return rule.getEffectiveMessage();
    }
}
