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
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Thread-safe {@link RuleRegistry} using a 3-tier lookup path: direct exact class/method map,
 * string-cached parameter-descriptor matching, and a per-instance {@link WeakClassCache} for
 * supertype matching (avoiding {@link ClassValue} pinning across hot-reloads).
 */
public final class MatchingRuleRegistry implements RuleRegistry {

    private static final int MAX_CACHE_SIZE = 16384;
    private static final int MAX_PER_CLASS_CACHE_SIZE = 256;

    private final List<CompiledRule> rules;
    private final Map<String, PhaseHandlers> directHandlersByKey;
    private final boolean hasSupertypeMatchers;
    private final boolean hasParamMatchers;
    private final ConcurrentHashMap<String, PhaseHandlers> resolvedCache;
    // Intentionally uses a per-instance weak-key cache instead of java.lang.ClassValue because
    // ClassValue attaches computed values strongly to target Class<?>, which would pin
    // RuleHandler instances and leak retired BundleClassLoaders across hot-reloads.
    private final WeakClassCache<ConcurrentHashMap<String, PhaseHandlers>> perClassCaches;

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
        this.perClassCaches = new WeakClassCache<>(new Supplier<ConcurrentHashMap<String, PhaseHandlers>>() {
            @Override
            public ConcurrentHashMap<String, PhaseHandlers> get() {
                return new ConcurrentHashMap<>();
            }
        });
    }

    /**
     * Builds an immutable registry index from the given compiled rules.
     *
     * @param compiledRules compiled rules to index (may be {@code null} or empty)
     * @return the constructed {@link MatchingRuleRegistry}
     */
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

    /** {@inheritDoc} */
    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass) {
        return resolvePhaseHandlers(targetKey, targetClass).all;
    }

    /** {@inheritDoc} */
    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, boolean exit) {
        return resolvePhaseHandlers(targetKey, targetClass).forPhase(exit);
    }

    private PhaseHandlers resolvePhaseHandlers(String targetKey, Class<?> targetClass) {
        if (targetKey == null || rules.isEmpty()) {
            return PhaseHandlers.EMPTY;
        }

        if (!hasSupertypeMatchers && !hasParamMatchers) {
            PhaseHandlers cached = resolvedCache.get(targetKey);
            if (cached != null) {
                return cached;
            }
            return resolveTier1Miss(targetKey);
        }

        if (!hasSupertypeMatchers) {
            return resolveFromStringCache(targetKey);
        }

        if (targetClass != null) {
            ConcurrentHashMap<String, PhaseHandlers> perClass = perClassCaches.getOrCreate(targetClass);
            PhaseHandlers cached = perClass.get(targetKey);
            if (cached != null) {
                return cached;
            }
            ParsedTargetKey parsed = parseTargetKey(targetKey);
            PhaseHandlers result;
            if (parsed == null) {
                result = PhaseHandlers.EMPTY;
            } else {
                result = computeMatches(parsed, targetClass);
            }
            if (perClass.size() < MAX_PER_CLASS_CACHE_SIZE) {
                perClass.putIfAbsent(targetKey, result);
            }
            return result;
        }

        return resolveFromStringCache(targetKey);
    }

    private PhaseHandlers resolveTier1Miss(String targetKey) {
        int parenIdx = targetKey.indexOf('(');
        PhaseHandlers result;
        if (parenIdx == 0) {
            result = PhaseHandlers.EMPTY;
        } else {
            String lookupKey;
            if (parenIdx > 0) {
                lookupKey = targetKey.substring(0, parenIdx);
            } else {
                lookupKey = targetKey;
            }
            PhaseHandlers direct = directHandlersByKey.get(lookupKey);
            if (direct != null) {
                result = direct;
            } else {
                result = PhaseHandlers.EMPTY;
            }
        }
        if (resolvedCache.size() < MAX_CACHE_SIZE) {
            resolvedCache.putIfAbsent(targetKey, result);
        }
        return result;
    }

    private PhaseHandlers resolveFromStringCache(String targetKey) {
        PhaseHandlers cached = resolvedCache.get(targetKey);
        if (cached != null) {
            return cached;
        }

        ParsedTargetKey parsed = parseTargetKey(targetKey);
        PhaseHandlers result;
        if (parsed == null) {
            result = PhaseHandlers.EMPTY;
        } else {
            result = computeMatches(parsed, null);
        }
        if (resolvedCache.size() < MAX_CACHE_SIZE) {
            resolvedCache.putIfAbsent(targetKey, result);
        }
        return result;
    }

    private static ParsedTargetKey parseTargetKey(String targetKey) {
        int hashIndex = targetKey.indexOf('#');
        if (hashIndex <= 0 || hashIndex == targetKey.length() - 1) {
            return null;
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
        return new ParsedTargetKey(declaringClassName, methodName, paramsDescriptor);
    }

    private PhaseHandlers computeMatches(ParsedTargetKey parsed, Class<?> targetClass) {
        String declaringClassName = parsed.declaringClassName;
        String methodName = parsed.methodName;
        String paramsDescriptor = parsed.paramsDescriptor;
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
                        || (targetClass != null && ReflectHelpers.hasSupertype(targetClass, supertype))) {
                    matched.add(rule);
                }
            }
        }

        return PhaseHandlers.fromMatchedRules(matched);
    }

    /** {@inheritDoc} */
    @Override
    public boolean isEmpty() {
        return rules.isEmpty();
    }

    int tier3LiveEntryCount() {
        return perClassCaches.liveEntryCount();
    }

    int tier3TableSlotCount() {
        return perClassCaches.tableSlotCount();
    }

    private static final class ParsedTargetKey {
        final String declaringClassName;
        final String methodName;
        final String paramsDescriptor;

        ParsedTargetKey(String declaringClassName, String methodName, String paramsDescriptor) {
            this.declaringClassName = declaringClassName;
            this.methodName = methodName;
            this.paramsDescriptor = paramsDescriptor;
        }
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
