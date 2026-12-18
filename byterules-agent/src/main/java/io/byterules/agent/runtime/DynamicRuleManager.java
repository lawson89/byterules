package io.byterules.agent.runtime;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.MatchingRuleRegistry;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.agent.watch.DebouncedWatchService;
import io.byterules.bootstrap.AgentStatus;
import io.byterules.bootstrap.BundleStatus;
import io.byterules.bootstrap.ByteRulesStatus;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleRegistry;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;
import net.bytebuddy.utility.JavaModule;

import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DynamicRuleManager {

    private static final Logger LOGGER = Logger.getLogger(DynamicRuleManager.class.getName());
    private static final List<String> IGNORED_PACKAGE_PREFIXES = Collections.unmodifiableList(Arrays.asList(
            "io.byterules.agent.",
            "io.byterules.shaded.",
            "io.byterules.bootstrap.",
            "net.bytebuddy.",
            "jdk.internal.reflect.",
            "sun.reflect."));

    private final Instrumentation instrumentation;
    private final RuleSetCompiler compiler;
    private volatile List<Path> bundlePaths;
    private final boolean testModeEnabled;
    private final ClassLoader handlerParentClassLoader;
    private final Object lifecycleLock = new Object();

    private volatile CompiledRuleSet activeRuleSet;
    private ResettableClassFileTransformer activeTransformer;
    private Set<TargetMatcherSpec> activeTargetSpecs = Collections.emptySet();
    private final AtomicLong retransformationCount = new AtomicLong(0L);

    public DynamicRuleManager(Instrumentation instrumentation, Path bundlePath) {
        this(
                instrumentation,
                Collections.singletonList(Objects.requireNonNull(bundlePath, "bundlePath must not be null")));
    }

    public DynamicRuleManager(Instrumentation instrumentation, List<Path> bundlePaths) {
        this(
                instrumentation,
                new RuleSetCompiler(),
                bundlePaths,
                BundleLoader.isTestModeEnabled(),
                DynamicRuleManager.class.getClassLoader());
    }

    public DynamicRuleManager(
            Instrumentation instrumentation,
            List<Path> bundlePaths,
            boolean testModeEnabled,
            ClassLoader handlerParentClassLoader) {
        this(instrumentation, new RuleSetCompiler(), bundlePaths, testModeEnabled, handlerParentClassLoader);
    }

    public DynamicRuleManager(
            Instrumentation instrumentation,
            RuleSetCompiler compiler,
            List<Path> bundlePaths,
            boolean testModeEnabled,
            ClassLoader handlerParentClassLoader) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation must not be null");
        this.compiler = Objects.requireNonNull(compiler, "compiler must not be null");
        this.bundlePaths = normalizeBundlePaths(bundlePaths);
        this.testModeEnabled = testModeEnabled;
        if (handlerParentClassLoader != null) {
            this.handlerParentClassLoader = handlerParentClassLoader;
        } else {
            this.handlerParentClassLoader = DynamicRuleManager.class.getClassLoader();
        }
    }

    private static List<Path> normalizeBundlePaths(List<Path> paths) {
        if (paths == null || paths.isEmpty()) {
            throw new IllegalArgumentException("bundlePaths must not be null or empty");
        }
        List<Path> normalized = new ArrayList<>(paths.size());
        for (Path path : paths) {
            Objects.requireNonNull(path, "bundlePath element must not be null");
            normalized.add(path.toAbsolutePath().normalize());
        }
        return Collections.unmodifiableList(normalized);
    }

    public ReloadResult reload() {
        synchronized (lifecycleLock) {
            List<Path> currentBundlePaths = this.bundlePaths;
            CompiledRuleSet newRuleSet;
            try {
                newRuleSet = compiler.compile(currentBundlePaths, handlerParentClassLoader, testModeEnabled);
            } catch (Exception ex) {
                LOGGER.log(
                        Level.SEVERE,
                        "Failed to compile rules from " + currentBundlePaths + "; keeping previous rule set active",
                        ex);
                int currentBundleCount = 0;
                int currentRuleCount = 0;
                if (activeRuleSet != null) {
                    currentBundleCount = activeRuleSet.getBundleCount();
                    currentRuleCount = activeRuleSet.size();
                }
                String errorMessage = ex.getMessage();
                if (errorMessage == null || errorMessage.trim().isEmpty()) {
                    errorMessage = ex.getClass().getName();
                }
                publishFailureStatus(errorMessage);
                return ReloadResult.failure(currentBundleCount, currentRuleCount, errorMessage);
            }

            Set<TargetMatcherSpec> newTargetSpecs = extractTargetSpecs(newRuleSet);
            boolean targetsChanged = !newTargetSpecs.equals(activeTargetSpecs);

            if (!targetsChanged) {
                RuleDispatcher.setRegistry(newRuleSet.getRegistry());
                this.activeRuleSet = newRuleSet;
                publishSuccessStatus(newRuleSet);
                LOGGER.log(
                        Level.INFO,
                        "Reloaded {0} rules across {1} bundles (logic-only update, 0 class retransformations)",
                        new Object[]{newRuleSet.size(), newRuleSet.getBundleCount()});
                return ReloadResult.success(
                        newRuleSet.getBundleCount(),
                        newRuleSet.size(),
                        false,
                        Collections.emptyList());
            }

            Set<TargetMatcherSpec> oldTargetSpecs = this.activeTargetSpecs;
            RuleDispatcher.setRegistry(newRuleSet.getRegistry());

            if (this.activeTransformer != null) {
                this.activeTransformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.DISABLED);
                this.activeTransformer = null;
            }

            if (!newTargetSpecs.isEmpty()) {
                this.activeTransformer = installTransformer(newTargetSpecs);
            }

            List<Class<?>> deltaClasses = collectDeltaClasses(oldTargetSpecs, newTargetSpecs);
            List<String> retransformedNames = retransformDeltaClasses(deltaClasses);

            this.activeRuleSet = newRuleSet;
            this.activeTargetSpecs = newTargetSpecs;
            publishSuccessStatus(newRuleSet);

            LOGGER.log(
                    Level.INFO,
                    "Reloaded {0} rules across {1} bundles with target delta; retransformed {2} loaded classes",
                    new Object[]{newRuleSet.size(), newRuleSet.getBundleCount(), retransformedNames.size()});

            return ReloadResult.success(
                    newRuleSet.getBundleCount(),
                    newRuleSet.size(),
                    true,
                    retransformedNames);
        }
    }

    public ReloadResult updateBundlePaths(List<Path> newBundlePaths) {
        List<Path> normalized = normalizeBundlePaths(newBundlePaths);
        synchronized (lifecycleLock) {
            this.bundlePaths = normalized;
            return reload();
        }
    }

    public Set<Path> getWatchedDirectories() {
        synchronized (lifecycleLock) {
            Set<Path> dirs = new LinkedHashSet<>(DebouncedWatchService.defaultWatchedDirectories(bundlePaths));
            if (activeRuleSet != null) {
                for (CompiledRule rule : activeRuleSet.getCompiledRules()) {
                    HandlerSource source = rule.getDefinition().getHandlerSource();
                    if (source != null && source.getResolvedPath() != null) {
                        Path resolvedParent = source.getResolvedPath().toAbsolutePath().normalize().getParent();
                        if (resolvedParent != null && Files.isDirectory(resolvedParent)) {
                            dirs.add(resolvedParent);
                        }
                    }
                }
            }
            return Collections.unmodifiableSet(dirs);
        }
    }

    public void shutdown() {
        synchronized (lifecycleLock) {
            RuleDispatcher.setRegistry(RuleRegistry.empty());
            Set<TargetMatcherSpec> previousTargets = this.activeTargetSpecs;
            if (this.activeTransformer != null) {
                this.activeTransformer.reset(instrumentation, AgentBuilder.RedefinitionStrategy.DISABLED);
                this.activeTransformer = null;
            }
            this.activeTargetSpecs = Collections.emptySet();
            this.activeRuleSet = null;
            ByteRulesStatus.reset();

            if (!previousTargets.isEmpty()) {
                List<Class<?>> deltaClasses = collectDeltaClasses(previousTargets, Collections.emptySet());
                retransformDeltaClasses(deltaClasses);
            }
        }
    }

    private void publishSuccessStatus(CompiledRuleSet ruleSet) {
        ByteRulesStatus.update(new AgentStatus(
                true,
                toBundleStatuses(ruleSet),
                ruleSet.getBundleCount(),
                ruleSet.size(),
                retransformationCount.get(),
                System.currentTimeMillis(),
                true,
                null));
    }

    private void publishFailureStatus(String errorMessage) {
        boolean active = false;
        List<BundleStatus> bundles = Collections.emptyList();
        int bundleCount = 0;
        int ruleCount = 0;
        if (activeRuleSet != null) {
            active = true;
            bundles = toBundleStatuses(activeRuleSet);
            bundleCount = activeRuleSet.getBundleCount();
            ruleCount = activeRuleSet.size();
        }
        ByteRulesStatus.update(new AgentStatus(
                active,
                bundles,
                bundleCount,
                ruleCount,
                retransformationCount.get(),
                System.currentTimeMillis(),
                false,
                errorMessage));
    }

    private static List<BundleStatus> toBundleStatuses(CompiledRuleSet ruleSet) {
        Map<String, Integer> countsByBundle = new HashMap<>();
        for (CompiledRule compiledRule : ruleSet.getCompiledRules()) {
            String bundleId = compiledRule.getBundleMetadata().getId();
            Integer existing = countsByBundle.get(bundleId);
            if (existing == null) {
                countsByBundle.put(bundleId, 1);
            } else {
                countsByBundle.put(bundleId, existing + 1);
            }
        }

        List<BundleMetadata> bundles = ruleSet.getBundles();
        List<BundleStatus> statuses = new ArrayList<>(bundles.size());
        for (BundleMetadata metadata : bundles) {
            Integer count = countsByBundle.get(metadata.getId());
            int ruleCount = 0;
            if (count != null) {
                ruleCount = count;
            }
            statuses.add(new BundleStatus(
                    metadata.getId(),
                    metadata.getName(),
                    metadata.getVersion(),
                    metadata.getDescription(),
                    metadata.getCategory(),
                    metadata.getTags(),
                    metadata.isEnabled(),
                    ruleCount));
        }
        return Collections.unmodifiableList(statuses);
    }

    public List<Path> getBundlePaths() {
        return bundlePaths;
    }

    public CompiledRuleSet getActiveRuleSet() {
        return activeRuleSet;
    }

    public long getRetransformationCount() {
        return retransformationCount.get();
    }

    private ResettableClassFileTransformer installTransformer(final Set<TargetMatcherSpec> targetSpecs) {
        ElementMatcher.Junction<TypeDescription> combinedTypeMatcher = buildCombinedTypeMatcher(targetSpecs);
        final Advice voidAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(VoidMethodAdvice.class);
        final Advice nonVoidAdvice = Advice.withCustomMapping()
                .bind(TargetKey.class, TargetKeyOffsetMapping.INSTANCE)
                .to(NonVoidMethodAdvice.class);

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
                    Set<String> methodNames = collectMatchedMethodNames(
                            typeDescription.getName(),
                            targetSpecs,
                            supertype -> ElementMatchers.hasSuperType(ElementMatchers.named(supertype)).matches(typeDescription));
                    if (methodNames.isEmpty()) {
                        return builder;
                    }
                    ElementMatcher.Junction<MethodDescription> methodMatcher = ElementMatchers.none();
                    for (String methodName : methodNames) {
                        methodMatcher = methodMatcher.or(ElementMatchers.named(methodName));
                    }
                    ElementMatcher.Junction<MethodDescription> targetMethods = methodMatcher
                            .and(ElementMatchers.not(ElementMatchers.isAbstract()))
                            .and(ElementMatchers.not(ElementMatchers.isNative()));
                    
                    return builder
                            .visit(voidAdvice.on(targetMethods.and(ElementMatchers.returns(void.class))))
                            .visit(nonVoidAdvice.on(targetMethods.and(ElementMatchers.not(ElementMatchers.returns(void.class)))));
        })
                .installOn(instrumentation);
    }

    private List<Class<?>> collectDeltaClasses(
            Set<TargetMatcherSpec> oldTargetSpecs,
            Set<TargetMatcherSpec> newTargetSpecs) {
        List<Class<?>> delta = new ArrayList<>();
        Class<?>[] loadedClasses = instrumentation.getAllLoadedClasses();
        for (Class<?> loaded : loadedClasses) {
            if (!instrumentation.isModifiableClass(loaded) || isIgnoredClass(loaded)) {
                continue;
            }
            Predicate<String> supertypeMatcher = supertype -> MatchingRuleRegistry.hasSupertype(loaded, supertype);
            Set<String> oldMethods = collectMatchedMethodNames(loaded.getName(), oldTargetSpecs, supertypeMatcher);
            Set<String> newMethods = collectMatchedMethodNames(loaded.getName(), newTargetSpecs, supertypeMatcher);
            if (!oldMethods.equals(newMethods)) {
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

    private static Set<TargetMatcherSpec> extractTargetSpecs(CompiledRuleSet ruleSet) {
        if (ruleSet == null || ruleSet.isEmpty()) {
            return Collections.emptySet();
        }
        Set<TargetMatcherSpec> specs = new LinkedHashSet<>();
        for (CompiledRule rule : ruleSet.getCompiledRules()) {
            RuleDefinition def = rule.getDefinition();
            if (def.isEnabled()) {
                specs.add(def.getTarget());
            }
        }
        return Collections.unmodifiableSet(specs);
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

    private static Set<String> collectMatchedMethodNames(
            String typeName,
            Set<TargetMatcherSpec> targetSpecs,
            Predicate<String> supertypeMatcher) {
        if (targetSpecs.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> methodNames = new LinkedHashSet<>();
        for (TargetMatcherSpec spec : targetSpecs) {
            boolean matches = spec.matchesClassName(typeName);
            if (!matches && spec.hasSupertype()) {
                matches = supertypeMatcher.test(spec.getSupertype());
            }
            if (matches) {
                methodNames.add(spec.getMethod());
            }
        }
        return methodNames;
    }

    private static ElementMatcher.Junction<TypeDescription> createIgnoreMatcher() {
        ElementMatcher.Junction<TypeDescription> matcher = ElementMatchers.isSynthetic();
        for (String prefix : IGNORED_PACKAGE_PREFIXES) {
            matcher = matcher.or(ElementMatchers.nameStartsWith(prefix));
        }
        return matcher;
    }

    private static boolean isIgnoredClass(Class<?> clazz) {
        if (clazz == null || clazz.isArray() || clazz.isPrimitive() || clazz.isSynthetic()) {
            return true;
        }
        String name = clazz.getName();
        for (String prefix : IGNORED_PACKAGE_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return name.contains("$$ByteBuddy$$") || name.contains("$ByteBuddy$");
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
