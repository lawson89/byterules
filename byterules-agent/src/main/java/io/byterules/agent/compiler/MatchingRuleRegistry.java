package io.byterules.agent.compiler;

import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleRegistry;
import io.byterules.bootstrap.helpers.ReflectHelpers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
    private final Map<String, PhaseHandlers> directHandlersByKey;
    private final boolean hasSupertypeMatchers;
    private final boolean hasParamMatchers;
    private final ConcurrentHashMap<String, PhaseHandlers> resolvedCache;
    // Intentionally uses an instance WeakHashMap instead of java.lang.ClassValue because ClassValue
    // attaches computed values strongly to target Class<?>, which would pin RuleHandler instances
    // and leak retired BundleClassLoaders across hot-reloads.
    private final Map<Class<?>, ConcurrentHashMap<String, PhaseHandlers>> perClassCaches;

    private MatchingRuleRegistry(
            List<CompiledRule> rules,
            Map<String, PhaseHandlers> directHandlersByKey,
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

        Map<String, List<CompiledRule>> mutableDirect = new LinkedHashMap<>();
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
                    mutableDirect.computeIfAbsent(key, k -> new ArrayList<>()).add(rule);
                }
            }
        }

        Map<String, PhaseHandlers> safeDirect = new LinkedHashMap<>(mutableDirect.size());
        for (Map.Entry<String, List<CompiledRule>> entry : mutableDirect.entrySet()) {
            safeDirect.put(entry.getKey(), PhaseHandlers.fromMatchedRules(entry.getValue()));
        }

        return new MatchingRuleRegistry(
                safeRules,
                Collections.unmodifiableMap(safeDirect),
                supertype,
                params);
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass) {
        return resolvePhaseHandlers(targetKey, targetClass).all;
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, boolean exit) {
        return resolvePhaseHandlers(targetKey, targetClass).forPhase(exit);
    }

    private PhaseHandlers resolvePhaseHandlers(String targetKey, Class<?> targetClass) {
        if (targetKey == null || rules.isEmpty()) {
            return PhaseHandlers.EMPTY;
        }

        if (!hasSupertypeMatchers && !hasParamMatchers) {
            int parenIdx = targetKey.indexOf('(');
            String lookupKey = targetKey;
            if (parenIdx > 0) {
                lookupKey = targetKey.substring(0, parenIdx);
            }
            PhaseHandlers direct = directHandlersByKey.get(lookupKey);
            if (direct != null) {
                return direct;
            }
            return PhaseHandlers.EMPTY;
        }

        int hashIndex = targetKey.indexOf('#');
        if (hashIndex <= 0 || hashIndex == targetKey.length() - 1) {
            return PhaseHandlers.EMPTY;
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
            ConcurrentHashMap<String, PhaseHandlers> perClass = getOrCreatePerClassCache(targetClass);
            PhaseHandlers cached = perClass.get(targetKey);
            if (cached != null) {
                return cached;
            }
            PhaseHandlers result = computeMatches(
                    declaringClassName, methodName, paramsDescriptor, targetClass);
            if (perClass.size() < MAX_PER_CLASS_CACHE_SIZE) {
                perClass.putIfAbsent(targetKey, result);
            }
            return result;
        }

        return resolveFromStringCache(targetKey, declaringClassName, methodName, paramsDescriptor);
    }

    private PhaseHandlers resolveFromStringCache(
            String targetKey,
            String declaringClassName,
            String methodName,
            String paramsDescriptor) {
        PhaseHandlers cached = resolvedCache.get(targetKey);
        if (cached != null) {
            return cached;
        }

        PhaseHandlers result = computeMatches(declaringClassName, methodName, paramsDescriptor, null);
        if (resolvedCache.size() < MAX_CACHE_SIZE) {
            resolvedCache.putIfAbsent(targetKey, result);
        }
        return result;
    }

    private ConcurrentHashMap<String, PhaseHandlers> getOrCreatePerClassCache(Class<?> targetClass) {
        synchronized (perClassCaches) {
            ConcurrentHashMap<String, PhaseHandlers> perClass = perClassCaches.get(targetClass);
            if (perClass == null) {
                perClass = new ConcurrentHashMap<>();
                perClassCaches.put(targetClass, perClass);
            }
            return perClass;
        }
    }

    private PhaseHandlers computeMatches(
            String declaringClassName,
            String methodName,
            String paramsDescriptor,
            Class<?> targetClass) {
        List<CompiledRule> matched = new ArrayList<>();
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
                    matched.add(rule);
                }
            } else if (target.hasSupertype()) {
                String supertype = target.getSupertype();
                if (declaringClassName.equals(supertype)
                        || (targetClass != null && hasSupertype(targetClass, supertype))) {
                    matched.add(rule);
                }
            }
        }

        return PhaseHandlers.fromMatchedRules(matched);
    }

    @Override
    public boolean isEmpty() {
        return rules.isEmpty();
    }

    public static boolean hasSupertype(Class<?> candidate, String supertypeName) {
        return ReflectHelpers.hasSupertype(candidate, supertypeName);
    }

    private static final class PhaseHandlers {
        static final PhaseHandlers EMPTY = new PhaseHandlers(
                Collections.<RuleHandler>emptyList(),
                Collections.<RuleHandler>emptyList(),
                Collections.<RuleHandler>emptyList());

        final List<RuleHandler> all;
        final List<RuleHandler> enter;
        final List<RuleHandler> exit;

        private PhaseHandlers(List<RuleHandler> all, List<RuleHandler> enter, List<RuleHandler> exit) {
            this.all = all;
            this.enter = enter;
            this.exit = exit;
        }

        List<RuleHandler> forPhase(boolean exit) {
            if (exit) {
                return this.exit;
            }
            return this.enter;
        }

        static PhaseHandlers fromMatchedRules(Collection<CompiledRule> matchedRules) {
            if (matchedRules == null || matchedRules.isEmpty()) {
                return EMPTY;
            }
            Set<RuleHandler> seen = new LinkedHashSet<>(matchedRules.size());
            List<RuleHandler> enterList = new ArrayList<>();
            List<RuleHandler> exitList = new ArrayList<>();
            for (CompiledRule rule : matchedRules) {
                RuleHandler handler = rule.getHandler();
                if (handler == null || !seen.add(handler)) {
                    continue;
                }
                RuleWhen when = rule.getDefinition().getWhen();
                if (when.isEntry()) {
                    enterList.add(handler);
                }
                if (when.isExit()) {
                    exitList.add(handler);
                }
            }
            if (seen.isEmpty()) {
                return EMPTY;
            }
            List<RuleHandler> allList = Collections.unmodifiableList(new ArrayList<>(seen));
            List<RuleHandler> finalEnter;
            if (enterList.isEmpty()) {
                finalEnter = Collections.emptyList();
            } else if (enterList.size() == allList.size()) {
                finalEnter = allList;
            } else {
                finalEnter = Collections.unmodifiableList(enterList);
            }
            List<RuleHandler> finalExit;
            if (exitList.isEmpty()) {
                finalExit = Collections.emptyList();
            } else if (exitList.size() == allList.size()) {
                finalExit = allList;
            } else {
                finalExit = Collections.unmodifiableList(exitList);
            }
            return new PhaseHandlers(allList, finalEnter, finalExit);
        }
    }
}