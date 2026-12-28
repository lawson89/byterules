package io.byterules.agent.compiler;

import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import io.byterules.bootstrap.RuleRegistry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.lang.ref.WeakReference;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public final class MatchingRuleRegistry implements RuleRegistry {

    private static final int MAX_CACHE_SIZE = 16384;
    private static final int MAX_PER_CLASS_CACHE_SIZE = 256;
    private static final AtomicLong NEXT_REGISTRY_ID = new AtomicLong(0L);
    private static final ClassValue<AtomicReference<PerClassCacheEntry>> CLASS_CACHE =
            new ClassValue<AtomicReference<PerClassCacheEntry>>() {
                @Override
                protected AtomicReference<PerClassCacheEntry> computeValue(Class<?> type) {
                    return new AtomicReference<>();
                }
            };

    private final long registryId;
    private final List<CompiledRule> rules;
    private final Map<String, List<RuleHandler>> directHandlersByKey;
    private final boolean hasDynamicMatchers;
    private final boolean hasParamMatchers;
    private final ConcurrentHashMap<String, List<RuleHandler>> resolvedCache;
    private final Map<Class<?>, ConcurrentHashMap<String, List<RuleHandler>>> perClassMapOwners;

    private MatchingRuleRegistry(
            List<CompiledRule> rules,
            Map<String, List<RuleHandler>> directHandlersByKey,
            boolean hasDynamicMatchers,
            boolean hasParamMatchers) {
        this.registryId = NEXT_REGISTRY_ID.incrementAndGet();
        this.rules = rules;
        this.directHandlersByKey = directHandlersByKey;
        this.hasDynamicMatchers = hasDynamicMatchers;
        this.hasParamMatchers = hasParamMatchers;
        this.resolvedCache = new ConcurrentHashMap<>();
        this.perClassMapOwners = new WeakHashMap<>();
    }

    private static final class PerClassCacheEntry {
        final long registryId;
        final WeakReference<ConcurrentHashMap<String, List<RuleHandler>>> cacheRef;

        PerClassCacheEntry(long registryId, ConcurrentHashMap<String, List<RuleHandler>> cache) {
            this.registryId = registryId;
            this.cacheRef = new WeakReference<>(cache);
        }
    }

    public static MatchingRuleRegistry fromCompiledRules(List<CompiledRule> compiledRules) {
        List<CompiledRule> safeRules;
        if (compiledRules == null || compiledRules.isEmpty()) {
            safeRules = Collections.emptyList();
        } else {
            safeRules = Collections.unmodifiableList(new ArrayList<>(compiledRules));
        }

        Map<String, List<RuleHandler>> mutableDirect = new LinkedHashMap<>();
        boolean dynamic = false;
        boolean params = false;
        for (CompiledRule rule : safeRules) {
            TargetMatcherSpec target = rule.getDefinition().getTarget();
            if (target.hasSupertype() || target.hasClassRegex()) {
                dynamic = true;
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
                dynamic,
                params);
    }

    @Override
    public boolean supportsContextFreeResolution() {
        return true;
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, InvocationContext ctx) {
        Class<?> targetClass = null;
        Object self = null;
        if (ctx != null) {
            targetClass = ctx.targetClass();
            self = ctx.self();
        }
        return resolveHandlers(targetKey, targetClass, self);
    }

    @Override
    public List<RuleHandler> resolveHandlers(String targetKey, Class<?> targetClass, Object self) {
        if (targetKey == null || rules.isEmpty()) {
            return Collections.emptyList();
        }

        if (!hasDynamicMatchers && !hasParamMatchers) {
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
        List<String> paramTypes = null;
        int openParen = methodAndParams.indexOf('(');
        int closeParen = methodAndParams.lastIndexOf(')');
        if (openParen > 0 && closeParen == methodAndParams.length() - 1) {
            methodName = methodAndParams.substring(0, openParen);
            String rawParams = methodAndParams.substring(openParen + 1, closeParen);
            paramTypes = parseParamTypes(rawParams);
        }

        Class<?> runtimeClass = null;
        if (self != null) {
            runtimeClass = self.getClass();
        } else if (targetClass != null) {
            runtimeClass = targetClass;
        }

        if (runtimeClass == null) {
            runtimeClass = tryLoadClass(declaringClassName);
        }

        if (runtimeClass != null) {
            AtomicReference<PerClassCacheEntry> slot = CLASS_CACHE.get(runtimeClass);
            PerClassCacheEntry entry = slot.get();
            ConcurrentHashMap<String, List<RuleHandler>> perClass = null;
            if (entry != null && entry.registryId == this.registryId) {
                perClass = entry.cacheRef.get();
            }
            if (perClass == null) {
                perClass = getOrCreatePerClassCache(runtimeClass, slot);
            }
            List<RuleHandler> cached = perClass.get(targetKey);
            if (cached != null) {
                return cached;
            }
            String runtimeClassName = runtimeClass.getName();
            List<RuleHandler> result = computeMatches(
                    declaringClassName, methodName, paramTypes, runtimeClassName, runtimeClass);
            if (perClass.size() < MAX_PER_CLASS_CACHE_SIZE) {
                perClass.putIfAbsent(targetKey, result);
            }
            return result;
        }

        List<RuleHandler> cached = resolvedCache.get(targetKey);
        if (cached != null) {
            return cached;
        }

        List<RuleHandler> result = computeMatches(
                declaringClassName, methodName, paramTypes, declaringClassName, null);
        if (resolvedCache.size() < MAX_CACHE_SIZE) {
            resolvedCache.putIfAbsent(targetKey, result);
        }
        return result;
    }

    private ConcurrentHashMap<String, List<RuleHandler>> getOrCreatePerClassCache(
            Class<?> runtimeClass,
            AtomicReference<PerClassCacheEntry> slot) {
        ConcurrentHashMap<String, List<RuleHandler>> perClass;
        synchronized (perClassMapOwners) {
            perClass = perClassMapOwners.get(runtimeClass);
            if (perClass == null) {
                perClass = new ConcurrentHashMap<>();
                perClassMapOwners.put(runtimeClass, perClass);
            }
        }
        PerClassCacheEntry candidate = new PerClassCacheEntry(this.registryId, perClass);
        while (true) {
            PerClassCacheEntry current = slot.get();
            if (current != null && current.registryId > this.registryId && current.cacheRef.get() != null) {
                break;
            }
            if (slot.compareAndSet(current, candidate)) {
                break;
            }
        }
        return perClass;
    }

    private List<RuleHandler> computeMatches(
            String declaringClassName,
            String methodName,
            List<String> paramTypes,
            String runtimeClassName,
            Class<?> runtimeClass) {
        Set<RuleHandler> matched = new LinkedHashSet<>();
        for (CompiledRule rule : rules) {
            TargetMatcherSpec target = rule.getDefinition().getTarget();
            if (!target.matchesMethod(methodName)) {
                continue;
            }
            if (paramTypes != null) {
                if (!target.matchesParameters(paramTypes)) {
                    continue;
                }
            } else if (target.hasParams()) {
                continue;
            }
            if (matchesTarget(target, declaringClassName, runtimeClassName, runtimeClass)) {
                matched.add(rule.getHandler());
            }
        }

        if (matched.isEmpty()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(matched));
    }

    private static List<String> parseParamTypes(String rawParams) {
        if (rawParams.isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = rawParams.split(",");
        List<String> result = new ArrayList<>(parts.length);
        for (String part : parts) {
            result.add(part.trim());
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
