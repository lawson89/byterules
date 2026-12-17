package io.byterules.agent.compiler;

import io.byterules.agent.config.HandlerSourceType;
import io.byterules.agent.config.RuleConfig;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.agent.config.TomlRuleLoader;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleRegistry;
import org.apache.commons.jexl3.JexlEngine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class RuleSetCompiler {

    private final TomlRuleLoader ruleLoader;
    private final JavaFileRuleCompiler javaCompiler;
    private final JexlEngine jexlEngine;

    public RuleSetCompiler() {
        this(new TomlRuleLoader(), new JavaFileRuleCompiler(), JexlEngineFactory.createDefaultEngine());
    }

    public RuleSetCompiler(
            TomlRuleLoader ruleLoader,
            JavaFileRuleCompiler javaCompiler,
            JexlEngine jexlEngine) {
        this.ruleLoader = Objects.requireNonNull(ruleLoader, "ruleLoader must not be null");
        this.javaCompiler = Objects.requireNonNull(javaCompiler, "javaCompiler must not be null");
        this.jexlEngine = Objects.requireNonNull(jexlEngine, "jexlEngine must not be null");
    }

    public CompiledRuleSet compile(Path rulesFile) {
        return compile(rulesFile, null, TomlRuleLoader.isTestModeEnabled());
    }

    public CompiledRuleSet compile(Path rulesFile, ClassLoader parentClassLoader) {
        return compile(rulesFile, parentClassLoader, TomlRuleLoader.isTestModeEnabled());
    }

    public CompiledRuleSet compile(Path rulesFile, ClassLoader parentClassLoader, boolean testModeEnabled) {
        RuleConfig config = ruleLoader.load(rulesFile, testModeEnabled);
        return compile(config, parentClassLoader, testModeEnabled);
    }

    public CompiledRuleSet compile(RuleConfig config, ClassLoader parentClassLoader) {
        if (config == null) {
            throw new RuleCompilationException("RuleConfig must not be null");
        }
        return compile(config, parentClassLoader, config.isTestModeEnabled());
    }

    public CompiledRuleSet compile(RuleConfig config, ClassLoader parentClassLoader, boolean testModeEnabled) {
        if (config == null) {
            throw new RuleCompilationException("RuleConfig must not be null");
        }

        List<CompiledRule> compiledRules = new ArrayList<>();
        Map<String, List<RuleHandler>> handlersByKey = new LinkedHashMap<>();

        for (RuleDefinition rule : config.getRules()) {
            if (!rule.isEnabled()) {
                continue;
            }
            if (rule.getMode() == RuleMode.TEST && !testModeEnabled) {
                continue;
            }

            RuleHandler handler = compileSingleRule(rule, parentClassLoader);
            List<String> targetKeys = buildTargetKeys(rule);
            compiledRules.add(new CompiledRule(rule, handler, targetKeys));

            for (String key : targetKeys) {
                List<RuleHandler> list = handlersByKey.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                    handlersByKey.put(key, list);
                }
                list.add(handler);
            }
        }

        RuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(compiledRules, handlersByKey);
        return new CompiledRuleSet(compiledRules, registry);
    }

    private RuleHandler compileSingleRule(RuleDefinition rule, ClassLoader parentClassLoader) {
        HandlerSourceType type = rule.getHandlerSource().getType();
        if (type == HandlerSourceType.JAVA_FILE) {
            return javaCompiler.compile(rule, parentClassLoader);
        }
        if (type == HandlerSourceType.JEXL_EXPR || type == HandlerSourceType.JEXL_SCRIPT) {
            return JexlRuleHandler.compile(rule, jexlEngine);
        }
        throw new RuleCompilationException(
                "Unsupported handler source type '" + type + "' for rule '" + rule.getId() + "'");
    }

    private static List<String> buildTargetKeys(RuleDefinition rule) {
        Set<String> keys = new LinkedHashSet<>();
        TargetMatcherSpec target = rule.getTarget();
        String method = target.getMethod();
        for (String className : target.getClasses()) {
            keys.add(className + "#" + method);
        }
        if (target.hasSupertype()) {
            keys.add("supertype:" + target.getSupertype() + "#" + method);
        }
        if (target.hasClassRegex()) {
            keys.add("regex:" + target.getClassRegex() + "#" + method);
        }
        keys.add(rule.getId());
        return new ArrayList<>(keys);
    }
}
