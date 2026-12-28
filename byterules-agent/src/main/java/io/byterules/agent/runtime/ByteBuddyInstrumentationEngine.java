package io.byterules.agent.runtime;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.MatchingRuleRegistry;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.RuleDispatcher;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.method.ParameterDescription;
import net.bytebuddy.description.method.ParameterList;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;
import net.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Package-private Byte Buddy instrumentation engine responsible for phase-aware advice
 * installation, delta loaded-class discovery, and class retransformation.
 */
final class ByteBuddyInstrumentationEngine {

    private static final Logger LOGGER = Logger.getLogger(ByteBuddyInstrumentationEngine.class.getName());
    private static final List<String> IGNORED_PACKAGE_PREFIXES = Collections.unmodifiableList(Arrays.asList(
            "io.byterules.agent.",
            "io.byterules.shaded.",
            "io.byterules.bootstrap.",
            "io.byterules.studio.",
            "net.bytebuddy.",
            "java.lang.invoke.",
            "jdk.internal.",
            "sun.reflect.",
            "sun.misc.",
            "com.sun.proxy.",
            "jdk.proxy"));
    private static final List<String> IGNORED_NAME_SUBSTRINGS = Collections.unmodifiableList(Arrays.asList(
            "$$ByteBuddy$$",
            "$ByteBuddy$",
            "$$Lambda"));

    private final Instrumentation instrumentation;
    private final AtomicLong retransformationCount = new AtomicLong(0L);

    private ResettableClassFileTransformer activeTransformer;
    private Map<TargetMatcherSpec, RuleWhen> activeTargetPhases = Collections.emptyMap();

    ByteBuddyInstrumentationEngine(Instrumentation instrumentation) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation must not be null");
    }

    static Map<TargetMatcherSpec, RuleWhen> extractTargetPhases(CompiledRuleSet ruleSet) {
        if (ruleSet == null || ruleSet.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<TargetMatcherSpec, RuleWhen> phases = new LinkedHashMap<>();
        for (CompiledRule rule : ruleSet.getCompiledRules()) {
            RuleDefinition def = rule.getDefinition();
            if (def.isEnabled()) {
                TargetMatcherSpec spec = def.getTarget();
                RuleWhen existing = phases.get(spec);
                phases.put(spec, combineWhen(existing, def.getWhen()));
            }
        }
        return Collections.unmodifiableMap(phases);
    }

    boolean targetsChanged(Map<TargetMatcherSpec, RuleWhen> newTargetPhases) {
        return !activeTargetPhases.equals(newTargetPhases);
    }

    long getRetransformationCount() {
        return retransformationCount.get();
    }

    List<String> applyTargetChanges(Map<TargetMatcherSpec, RuleWhen> newTargetPhases) {
        Map<TargetMatcherSpec, RuleWhen> oldTargetPhases = this.activeTargetPhases;
        ResettableClassFileTransformer previousTransformer = this.activeTransformer;
        if (previousTransformer != null) {
            previousTransformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.DISABLED);
            this.activeTransformer = null;
        }

        List<Class<?>> deltaClasses = Collections.emptyList();
        boolean retransformAttempted = false;
        try {
            if (!newTargetPhases.isEmpty()) {
                this.activeTransformer = installTransformer(newTargetPhases);
            }
            deltaClasses = collectDeltaClasses(oldTargetPhases, newTargetPhases);
            retransformAttempted = true;
            List<String> retransformedNames = retransformDeltaClasses(deltaClasses);
            this.activeTargetPhases = newTargetPhases;
            return retransformedNames;
        } catch (Throwable ex) {
            rollbackTransformer(oldTargetPhases, deltaClasses, retransformAttempted);
            if (ex instanceof VirtualMachineError) {
                throw (VirtualMachineError) ex;
            }
            if (ex instanceof Error) {
                throw (Error) ex;
            }
            if (ex instanceof RuntimeException) {
                throw (RuntimeException) ex;
            }
            throw new IllegalStateException("Unexpected failure applying Byte Buddy target changes", ex);
        }
    }

    private void rollbackTransformer(
            Map<TargetMatcherSpec, RuleWhen> oldTargetPhases,
            List<Class<?>> deltaClasses,
            boolean retransformAttempted) {
        if (this.activeTransformer != null) {
            try {
                this.activeTransformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.DISABLED);
            } catch (Throwable ignored) {
                // Best-effort cleanup
            }
            this.activeTransformer = null;
        }
        if (!oldTargetPhases.isEmpty()) {
            try {
                this.activeTransformer = installTransformer(oldTargetPhases);
            } catch (Throwable restoreEx) {
                LOGGER.log(
                        Level.SEVERE,
                        "Failed to restore previous Byte Buddy transformer after reload failure",
                        restoreEx);
            }
        }
        if (retransformAttempted && !deltaClasses.isEmpty()) {
            for (Class<?> clazz : deltaClasses) {
                try {
                    instrumentation.retransformClasses(clazz);
                } catch (Throwable retransformEx) {
                    LOGGER.log(
                            Level.WARNING,
                            "Best-effort rollback retransformation failed for " + clazz.getName(),
                            retransformEx);
                }
            }
        }
    }

    void shutdown() {
        Map<TargetMatcherSpec, RuleWhen> previousTargets = this.activeTargetPhases;
        if (this.activeTransformer != null) {
            this.activeTransformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.DISABLED);
            this.activeTransformer = null;
        }
        this.activeTargetPhases = Collections.emptyMap();

        if (!previousTargets.isEmpty()) {
            List<Class<?>> deltaClasses = collectDeltaClasses(previousTargets, Collections.emptyMap());
            retransformDeltaClasses(deltaClasses);
        }
    }

    private ResettableClassFileTransformer installTransformer(final Map<TargetMatcherSpec, RuleWhen> targetPhases) {
        ElementMatcher.Junction<TypeDescription> combinedTypeMatcher = buildCombinedTypeMatcher(targetPhases.keySet());
        final Advice methodEntryAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(MethodEntryAdvice.class);
        final Advice voidExitAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(VoidMethodExitAdvice.class);
        final Advice nonVoidExitAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(NonVoidMethodExitAdvice.class);
        final Advice ctorExitAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(ConstructorExitAdvice.class);
        final Advice voidBothAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(VoidMethodAdvice.class);
        final Advice nonVoidBothAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(NonVoidMethodAdvice.class);
        final Advice ctorBothAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(ConstructorAdvice.class);

        return new AgentBuilder.Default()
                .disableClassFormatChanges()
                .assureReadEdgeTo(instrumentation, RuleDispatcher.class)
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with((Instrumentation inst) -> Collections.emptyList())
                .with(AgentBuilder.InitializationStrategy.NoOp.INSTANCE)
                .with(AgentBuilder.TypeStrategy.Default.REDEFINE)
                .with(createErrorLoggingListener())
                .ignore(createIgnoreMatcher())
                .type(combinedTypeMatcher)
                .transform((DynamicType.Builder<?> builder, TypeDescription typeDescription, ClassLoader classLoader, JavaModule module, ProtectionDomain protectionDomain) -> {
                    List<Map.Entry<TargetMatcherSpec, RuleWhen>> matchingEntries = collectMatchingEntries(
                            typeDescription.getName(),
                            targetPhases,
                            supertype -> ElementMatchers.hasSuperType(ElementMatchers.named(supertype)).matches(typeDescription));
                    if (matchingEntries.isEmpty()) {
                        return builder;
                    }

                    boolean hasEntryOnly = false;
                    boolean hasExitOnlyMethod = false;
                    boolean hasExitOnlyCtor = false;
                    boolean hasBothMethod = false;
                    boolean hasBothCtor = false;
                    for (Map.Entry<TargetMatcherSpec, RuleWhen> entry : matchingEntries) {
                        RuleWhen w = entry.getValue();
                        boolean hasCtor = entry.getKey().hasConstructor();
                        boolean hasMethod = entry.getKey().hasNonConstructorMethod();
                        if (w == RuleWhen.ENTRY) {
                            hasEntryOnly = true;
                        } else if (w == RuleWhen.EXIT) {
                            if (hasCtor) {
                                hasExitOnlyCtor = true;
                            }
                            if (hasMethod) {
                                hasExitOnlyMethod = true;
                            }
                        } else if (w == RuleWhen.BOTH) {
                            if (hasCtor) {
                                hasBothCtor = true;
                            }
                            if (hasMethod) {
                                hasBothMethod = true;
                            }
                        }
                    }

                    ElementMatcher.Junction<MethodDescription> eligible = ElementMatchers
                            .not(ElementMatchers.isAbstract())
                            .and(ElementMatchers.not(ElementMatchers.isNative()));

                    DynamicType.Builder<?> current = builder;
                    if (hasEntryOnly) {
                        current = current.visit(methodEntryAdvice.on(eligible
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.ENTRY)));
                    }
                    if (hasExitOnlyMethod) {
                        current = current.visit(voidExitAdvice.on(eligible
                                .and(ElementMatchers.isMethod())
                                .and(ElementMatchers.returns(void.class))
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.EXIT)));
                        current = current.visit(nonVoidExitAdvice.on(eligible
                                .and(ElementMatchers.isMethod())
                                .and(ElementMatchers.not(ElementMatchers.returns(void.class)))
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.EXIT)));
                    }
                    if (hasExitOnlyCtor) {
                        current = current.visit(ctorExitAdvice.on(eligible
                                .and(ElementMatchers.isConstructor())
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.EXIT)));
                    }
                    if (hasBothMethod || (hasEntryOnly && hasExitOnlyMethod)) {
                        current = current.visit(voidBothAdvice.on(eligible
                                .and(ElementMatchers.isMethod())
                                .and(ElementMatchers.returns(void.class))
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.BOTH)));
                        current = current.visit(nonVoidBothAdvice.on(eligible
                                .and(ElementMatchers.isMethod())
                                .and(ElementMatchers.not(ElementMatchers.returns(void.class)))
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.BOTH)));
                    }
                    if (hasBothCtor || (hasEntryOnly && hasExitOnlyCtor)) {
                        current = current.visit(ctorBothAdvice.on(eligible
                                .and(ElementMatchers.isConstructor())
                                .and(md -> resolveMethodPhase(md, matchingEntries) == RuleWhen.BOTH)));
                    }
                    return current;
                })
                .installOn(instrumentation);
    }

    private List<Class<?>> collectDeltaClasses(
            Map<TargetMatcherSpec, RuleWhen> oldTargetPhases,
            Map<TargetMatcherSpec, RuleWhen> newTargetPhases) {
        List<Class<?>> delta = new ArrayList<>();
        Class<?>[] loadedClasses = instrumentation.getAllLoadedClasses();
        for (Class<?> loaded : loadedClasses) {
            if (!instrumentation.isModifiableClass(loaded) || isIgnoredClass(loaded)) {
                continue;
            }
            Predicate<String> supertypeMatcher = supertype -> MatchingRuleRegistry.hasSupertype(loaded, supertype);
            List<Map.Entry<TargetMatcherSpec, RuleWhen>> oldEntries =
                    collectMatchingEntries(loaded.getName(), oldTargetPhases, supertypeMatcher);
            List<Map.Entry<TargetMatcherSpec, RuleWhen>> newEntries =
                    collectMatchingEntries(loaded.getName(), newTargetPhases, supertypeMatcher);
            if (oldEntries.isEmpty() && newEntries.isEmpty()) {
                continue;
            }
            Set<String> oldMatched = collectMatchedMethodPhases(loaded, oldEntries);
            Set<String> newMatched = collectMatchedMethodPhases(loaded, newEntries);
            if (!oldMatched.equals(newMatched)) {
                delta.add(loaded);
            }
        }
        return delta;
    }

    private List<String> retransformDeltaClasses(List<Class<?>> deltaClasses) {
        if (deltaClasses.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> succeeded = new ArrayList<>(deltaClasses.size());
        try {
            instrumentation.retransformClasses(deltaClasses.toArray(new Class<?>[0]));
            for (Class<?> clazz : deltaClasses) {
                succeeded.add(clazz.getName());
            }
            retransformationCount.addAndGet(succeeded.size());
            return succeeded;
        } catch (UnmodifiableClassException batchFailure) {
            LOGGER.log(
                    Level.WARNING,
                    "Batch retransformation failed; falling back to per-class retransformation",
                    batchFailure);
            for (Class<?> clazz : deltaClasses) {
                try {
                    instrumentation.retransformClasses(clazz);
                    succeeded.add(clazz.getName());
                    retransformationCount.incrementAndGet();
                } catch (UnmodifiableClassException singleFailure) {
                    LOGGER.log(
                            Level.WARNING,
                            "Unable to retransform class " + clazz.getName(),
                            singleFailure);
                }
            }
            return succeeded;
        }
    }

    private static RuleWhen combineWhen(RuleWhen a, RuleWhen b) {
        if (a == null) {
            return b;
        }
        if (b == null || a == b) {
            return a;
        }
        return RuleWhen.BOTH;
    }

    private static RuleWhen resolveMethodPhase(
            MethodDescription methodDesc,
            List<Map.Entry<TargetMatcherSpec, RuleWhen>> matchingEntries) {
        String internalName = methodDesc.getInternalName();
        List<String> actualParams = null;
        RuleWhen combined = null;
        for (Map.Entry<TargetMatcherSpec, RuleWhen> entry : matchingEntries) {
            TargetMatcherSpec spec = entry.getKey();
            if (!spec.matchesMethod(internalName)) {
                continue;
            }
            if (spec.hasParams()) {
                if (actualParams == null) {
                    actualParams = extractParamTypeNames(methodDesc);
                }
                if (!spec.matchesParameters(actualParams)) {
                    continue;
                }
            }
            combined = combineWhen(combined, entry.getValue());
            if (combined == RuleWhen.BOTH) {
                break;
            }
        }
        return combined;
    }

    private static List<String> extractParamTypeNames(MethodDescription methodDesc) {
        ParameterList<?> parameters = methodDesc.getParameters();
        if (parameters.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> names = new ArrayList<>(parameters.size());
        for (ParameterDescription param : parameters) {
            names.add(param.getType().asErasure().getActualName());
        }
        return names;
    }

    private static Set<String> collectMatchedMethodPhases(
            Class<?> clazz,
            List<Map.Entry<TargetMatcherSpec, RuleWhen>> entries) {
        if (entries.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> matched = new LinkedHashSet<>();
        try {
            for (Method method : clazz.getDeclaredMethods()) {
                int modifiers = method.getModifiers();
                if (Modifier.isAbstract(modifiers) || Modifier.isNative(modifiers)) {
                    continue;
                }
                List<String> paramTypes = toTypeNames(method.getParameterTypes());
                RuleWhen phase = resolveReflectivePhase(method.getName(), paramTypes, entries);
                if (phase != null) {
                    matched.add(method.getName() + "(" + String.join(",", paramTypes) + "):" + phase.name());
                }
            }
            for (Constructor<?> ctor : clazz.getDeclaredConstructors()) {
                List<String> paramTypes = toTypeNames(ctor.getParameterTypes());
                RuleWhen phase = resolveReflectivePhase("<init>", paramTypes, entries);
                if (phase != null) {
                    matched.add("<init>(" + String.join(",", paramTypes) + "):" + phase.name());
                }
            }
        } catch (LinkageError ignored) {
            for (Map.Entry<TargetMatcherSpec, RuleWhen> entry : entries) {
                TargetMatcherSpec spec = entry.getKey();
                for (String methodName : spec.getMethods()) {
                    matched.add(methodName + ":" + entry.getValue().name());
                }
            }
        }
        return matched;
    }

    private static List<String> toTypeNames(Class<?>[] parameterTypes) {
        if (parameterTypes == null || parameterTypes.length == 0) {
            return Collections.emptyList();
        }
        List<String> names = new ArrayList<>(parameterTypes.length);
        for (Class<?> paramType : parameterTypes) {
            names.add(paramType.getTypeName());
        }
        return names;
    }

    private static RuleWhen resolveReflectivePhase(
            String methodName,
            List<String> paramTypes,
            List<Map.Entry<TargetMatcherSpec, RuleWhen>> entries) {
        RuleWhen combined = null;
        for (Map.Entry<TargetMatcherSpec, RuleWhen> entry : entries) {
            TargetMatcherSpec spec = entry.getKey();
            if (!spec.matchesMethod(methodName)) {
                continue;
            }
            if (spec.hasParams() && !spec.matchesParameters(paramTypes)) {
                continue;
            }
            combined = combineWhen(combined, entry.getValue());
            if (combined == RuleWhen.BOTH) {
                break;
            }
        }
        return combined;
    }

    private static ElementMatcher.Junction<TypeDescription> buildCombinedTypeMatcher(
            Set<TargetMatcherSpec> targetSpecs) {
        ElementMatcher.Junction<TypeDescription> matcher = ElementMatchers.none();
        for (TargetMatcherSpec spec : targetSpecs) {
            for (String className : spec.getClasses()) {
                matcher = matcher.or(ElementMatchers.named(className));
            }
            if (spec.hasSupertype()) {
                matcher = matcher.or(ElementMatchers.hasSuperType(ElementMatchers.named(spec.getSupertype())));
            }
            if (spec.hasClassRegex()) {
                matcher = matcher.or(ElementMatchers.nameMatches(spec.getClassRegex()));
            }
        }
        return matcher;
    }

    private static List<Map.Entry<TargetMatcherSpec, RuleWhen>> collectMatchingEntries(
            String typeName,
            Map<TargetMatcherSpec, RuleWhen> targetPhases,
            Predicate<String> supertypeMatcher) {
        if (targetPhases.isEmpty()) {
            return Collections.emptyList();
        }
        List<Map.Entry<TargetMatcherSpec, RuleWhen>> entries = new ArrayList<>();
        for (Map.Entry<TargetMatcherSpec, RuleWhen> entry : targetPhases.entrySet()) {
            TargetMatcherSpec spec = entry.getKey();
            boolean matches = spec.matchesClassName(typeName);
            if (!matches && spec.hasSupertype()) {
                matches = supertypeMatcher.test(spec.getSupertype());
            }
            if (matches) {
                entries.add(entry);
            }
        }
        return entries;
    }

    static ElementMatcher.Junction<TypeDescription> createIgnoreMatcher() {
        ElementMatcher.Junction<TypeDescription> matcher = ElementMatchers.isSynthetic();
        for (String prefix : IGNORED_PACKAGE_PREFIXES) {
            matcher = matcher.or(ElementMatchers.nameStartsWith(prefix));
        }
        for (String substring : IGNORED_NAME_SUBSTRINGS) {
            matcher = matcher.or(ElementMatchers.nameContains(substring));
        }
        return matcher;
    }

    private static boolean isIgnoredClass(Class<?> clazz) {
        if (clazz == null || clazz.isArray() || clazz.isPrimitive() || clazz.isSynthetic()) {
            return true;
        }
        return isIgnoredTypeName(clazz.getName());
    }

    static boolean isIgnoredTypeName(String typeName) {
        if (typeName == null) {
            return true;
        }
        for (String prefix : IGNORED_PACKAGE_PREFIXES) {
            if (typeName.startsWith(prefix)) {
                return true;
            }
        }
        for (String substring : IGNORED_NAME_SUBSTRINGS) {
            if (typeName.contains(substring)) {
                return true;
            }
        }
        return false;
    }

    private static AgentBuilder.Listener createErrorLoggingListener() {
        return new AgentBuilder.Listener.Adapter() {
            @Override
            public void onError(
                    String typeName,
                    ClassLoader classLoader,
                    JavaModule module,
                    boolean loaded,
                    Throwable throwable) {
                LOGGER.log(
                        Level.WARNING,
                        "Byte Buddy instrumentation error on type " + typeName,
                        throwable);
            }
        };
    }
}
