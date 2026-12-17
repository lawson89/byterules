package io.byterules.agent.compiler;

import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleRegistry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public final class MatchingRuleRegistry implements RuleRegistry {

    private static final int MAX_CACHE_SIZE = 16384;

    private final List<CompiledRule> rules;
    private final Map<String, List<RuleHandler>> directHandlersByKey;
    private final boolean hasDynamicMatchers;
    private final ConcurrentHashMap<String, List<RuleHandler>> resolvedCache;

    private MatchingRuleRegistry(
            List<CompiledRule> rules,
            Map<String, List<RuleHandler>> directHandlersByKey,
            boolean hasDynamicMatchers) {
        this.rules = rules;
        this.directHandlersByKey = directHandlersByKey;
        this.hasDynamicMatchers = hasDynamicMatchers;
        this.resolvedCache = new ConcurrentHashMap<String, List<RuleHandler>>();
    }

    public static MatchingRuleRegistry fromCompiledRules(
            List<CompiledRule> compiledRules,
            Map<String, List<RuleHandler>> directHandlersByKey) {
        List<CompiledRule> safeRules;
        if (compiledRules == null || compiledRules.isEmpty()) {
            safeRules = Collections.emptyList();
        } else {
            safeRules = Collections.unmodifiableList(new ArrayList<CompiledRule>(compiledRules));
        }

        Map<String, List<RuleHandler>> safeDirect = new LinkedHashMap<String, List<RuleHandler>>();
        if (directHandlersByKey != null) {
            for (Map.Entry<String, List<RuleHandler>> entry : directHandlersByKey.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    safeDirect.put(
                            entry.getKey(),
                            Collections.unmodifiableList(new ArrayList<RuleHandler>(entry.getValue())));
                }
            }
        }

        boolean dynamic = false;
        for (CompiledRule rule : safeRules) {
            TargetMatcherSpec target = rule.getDefinition().getTarget();
            if (target.hasSupertype() || target.hasClassRegex()) {
                dynamic = true;
                break;
            }
        }

        return new MatchingRuleRegistry(
                safeRules,
                Collections.unmodifiableMap(safeDirect),
                dynamic);
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx) {
        if (targetKey == null || rules.isEmpty()) {
            return Collections.emptyList();
        }

        if (!hasDynamicMatchers) {
            List<RuleHandler> direct = directHandlersByKey.get(targetKey);
            if (direct != null) {
                return direct;
            }
            return Collections.emptyList();
        }

        int hashIndex = targetKey.indexOf('#');
        if (hashIndex <= 0 || hashIndex == targetKey.length() - 1) {
            List<RuleHandler> direct = directHandlersByKey.get(targetKey);
            if (direct != null) {
                return direct;
            }
            return Collections.emptyList();
        }

        if (targetKey.startsWith("supertype:") || targetKey.startsWith("regex:")) {
            List<RuleHandler> direct = directHandlersByKey.get(targetKey);
            if (direct != null) {
                return direct;
            }
        }

        String declaringClassName = targetKey.substring(0, hashIndex);
        String methodName = targetKey.substring(hashIndex + 1);

        Class<?> runtimeClass = null;
        String runtimeClassName = declaringClassName;
        if (ctx != null && ctx.self() != null) {
            runtimeClass = ctx.self().getClass();
            runtimeClassName = runtimeClass.getName();
        }

        String cacheKey;
        if (runtimeClassName.equals(declaringClassName)) {
            cacheKey = targetKey;
        } else {
            cacheKey = targetKey + "|" + runtimeClassName;
        }

        List<RuleHandler> cached = resolvedCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        if (runtimeClass == null) {
            runtimeClass = tryLoadClass(declaringClassName);
        }

        Set<RuleHandler> matched = new LinkedHashSet<RuleHandler>();
        for (CompiledRule rule : rules) {
            TargetMatcherSpec target = rule.getDefinition().getTarget();
            if (!target.getMethod().equals(methodName)) {
                continue;
            }
            if (matchesTarget(target, declaringClassName, runtimeClassName, runtimeClass)) {
                matched.add(rule.getHandler());
            }
        }

        List<RuleHandler> result;
        if (matched.isEmpty()) {
            result = Collections.emptyList();
        } else {
            result = Collections.unmodifiableList(new ArrayList<RuleHandler>(matched));
        }

        if (resolvedCache.size() < MAX_CACHE_SIZE) {
            resolvedCache.putIfAbsent(cacheKey, result);
        }
        return result;
    }

    @Override
    public boolean isEmpty() {
        return rules.isEmpty();
    }

    public static boolean hasSupertype(Class<?> candidate, String supertypeName) {
        if (candidate == null || supertypeName == null || supertypeName.isEmpty()) {
            return false;
        }
        Deque<Class<?>> queue = new ArrayDeque<Class<?>>();
        Set<Class<?>> visited = new HashSet<Class<?>>();
        queue.add(candidate);
        visited.add(candidate);

        while (!queue.isEmpty()) {
            Class<?> current = queue.poll();
            if (current.getName().equals(supertypeName)) {
                return true;
            }
            Class<?> superClass = current.getSuperclass();
            if (superClass != null && visited.add(superClass)) {
                queue.add(superClass);
            }
            Class<?>[] interfaces = current.getInterfaces();
            for (Class<?> iface : interfaces) {
                if (visited.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        return false;
    }

    private static boolean matchesTarget(
            TargetMatcherSpec target,
            String declaringClassName,
            String runtimeClassName,
            Class<?> runtimeClass) {
        if (target.hasClasses()) {
            List<String> classes = target.getClasses();
            if (classes.contains(declaringClassName) || classes.contains(runtimeClassName)) {
                return true;
            }
        }
        if (target.hasClassRegex()) {
            Pattern pattern = target.getClassRegexPattern();
            if (pattern.matcher(declaringClassName).matches()
                    || pattern.matcher(runtimeClassName).matches()) {
                return true;
            }
        }
        if (target.hasSupertype()) {
            String supertype = target.getSupertype();
            if (declaringClassName.equals(supertype) || runtimeClassName.equals(supertype)) {
                return true;
            }
            if (runtimeClass != null && hasSupertype(runtimeClass, supertype)) {
                return true;
            }
        }
        return false;
    }

    private static Class<?> tryLoadClass(String className) {
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        if (tccl != null) {
            try {
                return Class.forName(className, false, tccl);
            } catch (ClassNotFoundException ignored) {
                // Fall through to agent classloader / bootstrap
            } catch (LinkageError ignored) {
                // Fall through
            }
        }
        try {
            return Class.forName(className, false, MatchingRuleRegistry.class.getClassLoader());
        } catch (ClassNotFoundException ignored) {
            return null;
        } catch (LinkageError ignored) {
            return null;
        }
    }
}
