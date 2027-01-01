package io.byterules.agent.compiler;

import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleFiles;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleMetadata;
import org.apache.commons.jexl3.JexlArithmetic;
import org.apache.commons.jexl3.JexlContext;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.JexlException;
import org.apache.commons.jexl3.JexlExpression;
import org.apache.commons.jexl3.JexlScript;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@link RuleHandler} implementation that compiles and evaluates an inline JEXL expression or
 * external {@code .jexl} script inside the ByteRules sandbox.
 */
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
        this.ruleMetadata = rule.toRuleMetadata();
        this.arithmetic = Objects.requireNonNull(arithmetic, "arithmetic must not be null");
        this.expression = expression;
        this.script = script;
    }

    /**
     * Compiles a JEXL expression or script rule with no extra {@code jexl_allow} static prefixes.
     *
     * @param rule rule definition whose handler source is {@code JEXL_EXPR} or {@code JEXL_SCRIPT}
     * @param engine configured JEXL engine
     * @return the compiled handler
     * @throws RuleCompilationException if parsing or variable allowlist validation fails
     */
    public static JexlRuleHandler compile(RuleDefinition rule, JexlEngine engine) {
        return compile(rule, engine, Collections.<String>emptyList());
    }

    /**
     * Compiles a JEXL expression or script rule and validates referenced variables and static
     * class prefixes against built-in variables and {@code jexlAllow}.
     *
     * @param rule rule definition whose handler source is {@code JEXL_EXPR} or {@code JEXL_SCRIPT}
     * @param engine configured JEXL engine
     * @param jexlAllow optional bundle-level {@code jexl_allow} prefix list
     * @return the compiled handler
     * @throws RuleCompilationException if parsing or variable allowlist validation fails
     */
    public static JexlRuleHandler compile(RuleDefinition rule, JexlEngine engine, List<String> jexlAllow) {
        if (rule == null) {
            throw new RuleCompilationException("RuleDefinition must not be null");
        }
        if (engine == null) {
            throw new RuleCompilationException("JexlEngine must not be null");
        }
        HandlerSource source = rule.getHandlerSource();
        if (source.getType() == HandlerSourceType.JEXL_EXPR) {
            String messagePrefix = "Failed to compile JEXL expression for rule '" + rule.getQualifiedId() + "': ";
            try {
                JexlExpression expr = engine.createExpression(source.getRawValue());
                Set<List<String>> variableChains;
                if (expr instanceof JexlScript) {
                    variableChains = ((JexlScript) expr).getVariables();
                } else {
                    variableChains = engine.createScript(source.getRawValue()).getVariables();
                }
                validateVariables(variableChains, jexlAllow, messagePrefix);
                return new JexlRuleHandler(rule, engine.getArithmetic(), expr, null);
            } catch (JexlException e) {
                throw new RuleCompilationException(messagePrefix + e.getMessage(), e);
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
            String messagePrefix = "Failed to compile JEXL script '" + normalized
                    + "' for rule '" + rule.getQualifiedId() + "': ";
            try {
                JexlScript compiledScript = engine.createScript(scriptText);
                validateVariables(compiledScript.getVariables(), jexlAllow, messagePrefix);
                return new JexlRuleHandler(rule, engine.getArithmetic(), null, compiledScript);
            } catch (JexlException e) {
                throw new RuleCompilationException(messagePrefix + e.getMessage(), e);
            }
        }
        throw new RuleCompilationException(
                "Rule '" + rule.getQualifiedId() + "' is not a JEXL handler: " + source.getType());
    }

    private static void validateVariables(
            Set<List<String>> variableChains,
            List<String> jexlAllow,
            String messagePrefix) {
        if (variableChains == null || variableChains.isEmpty()) {
            return;
        }
        for (List<String> chain : variableChains) {
            if (chain == null || chain.isEmpty()) {
                continue;
            }
            String root = chain.get(0);
            if (InvocationJexlContext.isBuiltInVariable(root)) {
                continue;
            }
            if (chain.size() > 1 && matchesAllowedStaticPrefix(chain, jexlAllow)) {
                continue;
            }
            throw new RuleCompilationException(messagePrefix + "Unknown JEXL variable '" + root + "'");
        }
    }

    private static boolean matchesAllowedStaticPrefix(List<String> chain, List<String> jexlAllow) {
        if (jexlAllow == null || jexlAllow.isEmpty()) {
            return false;
        }
        for (String rawEntry : jexlAllow) {
            if (rawEntry == null) {
                continue;
            }
            String entry = rawEntry.trim();
            if (entry.isEmpty()) {
                continue;
            }
            boolean wildcard = entry.endsWith(".*");
            String pattern;
            if (wildcard) {
                pattern = entry.substring(0, entry.length() - 2);
            } else {
                pattern = entry;
            }
            if (pattern.isEmpty()) {
                continue;
            }
            String[] segments = pattern.split("\\.");
            if (wildcard) {
                if (chain.size() > segments.length && startsWithSegments(chain, segments)) {
                    return true;
                }
            } else {
                if (chain.size() >= segments.length && startsWithSegments(chain, segments)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean startsWithSegments(List<String> chain, String[] segments) {
        for (int i = 0; i < segments.length; i++) {
            if (!segments[i].equals(chain.get(i))) {
                return false;
            }
        }
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public RuleMetadata metadata() {
        return ruleMetadata;
    }

    /** {@inheritDoc} */
    @Override
    public void onEnter(InvocationContext ctx) throws Throwable {
        if (rule.getWhen().isEntry()) {
            evaluateAndEnforce(ctx, false);
        }
    }

    /** {@inheritDoc} */
    @Override
    public void onExit(InvocationContext ctx) throws Throwable {
        if (rule.getWhen().isExit()) {
            evaluateAndEnforce(ctx, true);
        }
    }

    private void evaluateAndEnforce(InvocationContext ctx, boolean exitPhase) {
        int overridesBefore = ctx.returnValueOverrideCount();
        JexlContext jexlContext = new InvocationJexlContext(ctx);
        final Object result;
        if (expression != null) {
            result = expression.evaluate(jexlContext);
        } else {
            result = script.execute(jexlContext);
        }

        if (rule.getAction() == RuleAction.INJECT) {
            if (exitPhase && ctx.returnValueOverrideCount() == overridesBefore && result != null) {
                ctx.setReturnValue(result);
            }
            if (exitPhase && ctx.returnValueOverrideCount() > overridesBefore) {
                ctx.audit(RuleMetadata.ACTION_INJECT, rule.getEffectiveMessage());
            }
            return;
        }
        String message = resolveViolationMessage(result);
        if (message == null) {
            return;
        }
        ctx.enforce(message);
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
