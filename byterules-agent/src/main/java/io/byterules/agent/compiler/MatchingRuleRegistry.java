package io.byterules.agent.compiler;

import io.byterules.agent.config.TargetMatcherSpec;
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
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public final class MatchingRuleRegistry implements RuleRegistry {

    private static final int MAX_CACHE_SIZE = 16384;
    private static final int MAX_PER_CLASS_CACHE_SIZE = 256;

    private final List<CompiledRule> rules;
    private final Map<String, List<RuleHandler>> directHandlersByKey;
    private final boolean hasSupertypeMatchers;
    private final boolean hasParamMatchers;
    private final ConcurrentHashMap<String, List<RuleHandler>> resolvedCache;
    private final Map<Class<?>, ConcurrentHashMap<String, List<RuleHandler>>> perClassCaches;

    private MatchingRuleRegistry(
            List<CompiledRule> rules,
            Map<String, List<RuleHandler>> directHandlersByKey,
            boolean hasSupertypeMatchers,
            boolean hasParamMatchers) {
        this.rules = rules;
        this.directHandlersByKey = directHandlersByKey;
        this.hasSupertypeMatchers = hasSupertypeMatchers;
        this.hasParamMatchers = hasParamMatchers;
        this.resolvedCache = new ConcurrentHashMap<>();
        this.perClassCaches = new WeakHashMap<>();
    }

    public static MatchingRuleRegistry fromCompiledRules(List<CompiledRule> compiledRules) {
        List<CompiledRule> safeRules;
        if (compiledRules == null || compiledRules.isEmpty()) {
            safeRules = Collections.emptyList();
        } else {
            safeRules = Collections.unmodifiableList(new ArrayList<>(compiledRules));
        }

        Map<String, List<RuleHandler>> mutableDirect = new LinkedHashMap<>();
        boolean supertype = false;
        boolean params = false;
        for (CompiledRule rule : safeRules) {
            TargetMatcherSpec target = rule.getDefinition().getTarget();
            if (target.hasSupertype()) {
                supertype = true;
            }
            if (target.hasParams()) {
                params = true;
            }
            for (String method : target.getMethods()) {
                for (String className : target.getClasses()) {
                    String key = className + "#" + method;
                    mutableDirect.computeIfAbsent(key, k -> new ArrayList<>()).add(rule.getHandler());
                }
            }
        }

        Map<String, List<RuleHandler>> safeDirect = new LinkedHashMap<>(mutableDirect.size());
        for (Map.Entry<String, List<RuleHandler>> entry : mutableDirect.entrySet()) {
            safeDirect.put(entry.getKey(), Collections.unmodifiableList(entry.getValue()));
        }

        return new MatchingRuleRegistry(
                safeRules,
                Collections.unmodifiableMap(safeDirect),
                supertype,
                params);
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass) {
        if (targetKey == null || rules.isEmpty()) {
            return Collections.emptyList();
        }

        if (!hasSupertypeMatchers && !hasParamMatchers) {
            int parenIdx = targetKey.indexOf('(');
            String lookupKey = targetKey;
            if (parenIdx > 0) {
                lookupKey = targetKey.substring(0, parenIdx);
            }
            List<RuleHandler> direct = directHandlersByKey.get(lookupKey);
            if (direct != null) {
                return direct;
            }
            return Collections.emptyList();
        }

        int hashIndex = targetKey.indexOf('#');
        if (hashIndex <= 0 || hashIndex == targetKey.length() - 1) {
            return Collections.emptyList();
        }

        String declaringClassName = targetKey.substring(0, hashIndex);
        String methodAndParams = targetKey.substring(hashIndex + 1);
        String methodName = methodAndParams;
        String paramsDescriptor = null;
        int openParen = methodAndParams.indexOf('(');
        int closeParen = methodAndParams.lastIndexOf(')');
        if (openParen > 0 && closeParen == methodAndParams.length() - 1) {
            methodName = methodAndParams.substring(0, openParen);
            paramsDescriptor = methodAndParams.substring(openParen);
        }

        if (!hasSupertypeMatchers) {
            return resolveFromStringCache(targetKey, declaringClassName, methodName, paramsDescriptor);
        }

        if (targetClass != null) {
            ConcurrentHashMap<String, List<RuleHandler>> perClass = getOrCreatePerClassCache(targetClass);
            List<RuleHandler> cached = perClass.get(targetKey);
            if (cached != null) {
                return cached;
            }
            List<RuleHandler> result = computeMatches(
                    declaringClassName, methodName, paramsDescriptor, targetClass);
            if (perClass.size() < MAX_PER_CLASS_CACHE_SIZE) {
                perClass.putIfAbsent(targetKey, result);
            }
            return result;
        }

        return resolveFromStringCache(targetKey, declaringClassName, methodName, paramsDescriptor);
    }

    private List<RuleHandler> resolveFromStringCache(
            String targetKey,
            String declaringClassName,
            String methodName,
            String paramsDescriptor) {
        List<RuleHandler> cached = resolvedCache.get(targetKey);
        if (cached != null) {
            return cached;
        }

        List<RuleHandler> result = computeMatches(declaringClassName, methodName, paramsDescriptor, null);
        if (resolvedCache.size() < MAX_CACHE_SIZE) {
            resolvedCache.putIfAbsent(targetKey, result);
        }
        return result;
    }

    private ConcurrentHashMap<String, List<RuleHandler>> getOrCreatePerClassCache(Class<?> targetClass) {
        synchronized (perClassCaches) {
            ConcurrentHashMap<String, List<RuleHandler>> perClass = perClassCaches.get(targetClass);
            if (perClass == null) {
                perClass = new ConcurrentHashMap<>();
                perClassCaches.put(targetClass, perClass);
            }
            return perClass;
        }
    }

    private List<RuleHandler> computeMatches(
            String declaringClassName,
            String methodName,
            String paramsDescriptor,
            Class<?> targetClass) {
        Set<RuleHandler> matched = new LinkedHashSet<>();
        for (CompiledRule rule : rules) {
            TargetMatcherSpec target = rule.getDefinition().getTarget();
            if (!target.matchesMethod(methodName)) {
                continue;
            }
            if (target.hasParams()) {
                if (paramsDescriptor == null || !target.matchesParamsDescriptor(paramsDescriptor)) {
                    continue;
                }
            }
            if (target.hasClasses()) {
                if (target.getClasses().contains(declaringClassName)) {
                    matched.add(rule.getHandler());
                }
            } else if (target.hasSupertype()) {
                String supertype = target.getSupertype();
                if (declaringClassName.equals(supertype)
                        || (targetClass != null && hasSupertype(targetClass, supertype))) {
                    matched.add(rule.getHandler());
                }
            }
        }

        if (matched.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(matched));
    }

    @Override
    public boolean isEmpty() {
        return rules.isEmpty();
    }

    public static boolean hasSupertype(Class<?> candidate, String supertypeName) {
        if (candidate == null || supertypeName == null || supertypeName.isEmpty()) {
            return false;
        }
        Deque<Class<?>> queue = new ArrayDeque<>();
        Set<Class<?>> visited = new HashSet<>();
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
}