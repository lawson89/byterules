package io.byterules.agent.runtime;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.CompiledRuleSet;
import io.byterules.agent.compiler.MatchingRuleRegistry;
import io.byterules.agent.compiler.RuleSetCompiler;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.agent.config.TomlRuleLoader;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class DynamicRuleManager {

    private static final Logger LOGGER = Logger.getLogger(DynamicRuleManager.class.getName());

    private final Instrumentation instrumentation;
    private final RuleSetCompiler compiler;
    private volatile Path rulesFile;
    private final boolean testModeEnabled;
    private final ClassLoader handlerParentClassLoader;
    private final Object lifecycleLock = new Object();

    private volatile CompiledRuleSet activeRuleSet;
    private ResettableClassFileTransformer activeTransformer;
    private Set<TargetMatcherSpec> activeTargetSpecs = Collections.emptySet();
    private final AtomicLong reloadCount = new AtomicLong(0L);
    private final AtomicLong retransformationCount = new AtomicLong(0L);

    public DynamicRuleManager(Instrumentation instrumentation, Path rulesFile) {
        this(
                instrumentation,
                new RuleSetCompiler(),
                rulesFile,
                TomlRuleLoader.isTestModeEnabled(),
                DynamicRuleManager.class.getClassLoader());
    }

    public DynamicRuleManager(
            Instrumentation instrumentation,
            Path rulesFile,
            boolean testModeEnabled,
            ClassLoader handlerParentClassLoader) {
        this(instrumentation, new RuleSetCompiler(), rulesFile, testModeEnabled, handlerParentClassLoader);
    }

    public DynamicRuleManager(
            Instrumentation instrumentation,
            RuleSetCompiler compiler,
            Path rulesFile,
            boolean testModeEnabled,
            ClassLoader handlerParentClassLoader) {
        this.instrumentation = Objects.requireNonNull(instrumentation, "instrumentation must not be null");
        this.compiler = Objects.requireNonNull(compiler, "compiler must not be null");
        this.rulesFile = Objects.requireNonNull(rulesFile, "rulesFile must not be null").toAbsolutePath().normalize();
        this.testModeEnabled = testModeEnabled;
        if (handlerParentClassLoader != null) {
            this.handlerParentClassLoader = handlerParentClassLoader;
        } else {
            this.handlerParentClassLoader = DynamicRuleManager.class.getClassLoader();
        }
    }

    public ReloadResult reload() {
        synchronized (lifecycleLock) {
            Path currentRulesFile = this.rulesFile;
            CompiledRuleSet newRuleSet;
            try {
                newRuleSet = compiler.compile(currentRulesFile, handlerParentClassLoader, testModeEnabled);
            } catch (Exception ex) {
                LOGGER.log(
                        Level.SEVERE,
                        "Failed to compile rules from " + currentRulesFile + "; keeping previous rule set active",
                        ex);
                int currentSize = 0;
                if (activeRuleSet != null) {
                    currentSize = activeRuleSet.size();
                }
                return ReloadResult.failure(currentSize, ex.getMessage());
            }

            Set<TargetMatcherSpec> newTargetSpecs = extractTargetSpecs(newRuleSet);
            boolean targetsChanged = !newTargetSpecs.equals(activeTargetSpecs);

            if (!targetsChanged) {
                RuleDispatcher.setRegistry(newRuleSet.getRegistry());
                this.activeRuleSet = newRuleSet;
                this.reloadCount.incrementAndGet();
                LOGGER.log(
                        Level.INFO,
                        "Reloaded {0} rules (logic-only update, 0 class retransformations)",
                        newRuleSet.size());
                return ReloadResult.success(newRuleSet.size(), false, Collections.<String>emptyList());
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
            this.reloadCount.incrementAndGet();

            LOGGER.log(
                    Level.INFO,
                    "Reloaded {0} rules with target delta; retransformed {1} loaded classes",
                    new Object[]{newRuleSet.size(), retransformedNames.size()});

            return ReloadResult.success(newRuleSet.size(), true, retransformedNames);
        }
    }

    public ReloadResult updateRulesFile(Path newRulesFile) {
        Objects.requireNonNull(newRulesFile, "newRulesFile must not be null");
        synchronized (lifecycleLock) {
            this.rulesFile = newRulesFile.toAbsolutePath().normalize();
            return reload();
        }
    }

    public Set<Path> getWatchedDirectories() {
        synchronized (lifecycleLock) {
            Set<Path> dirs = new LinkedHashSet<Path>();
            Path parent = rulesFile.getParent();
            if (parent != null) {
                dirs.add(parent.toAbsolutePath().normalize());
                Path handlersDir = parent.resolve("handlers");
                if (Files.isDirectory(handlersDir)) {
                    dirs.add(handlersDir.toAbsolutePath().normalize());
                }
            }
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

            if (!previousTargets.isEmpty()) {
                List<Class<?>> deltaClasses = collectDeltaClasses(previousTargets, Collections.<TargetMatcherSpec>emptySet());
                retransformDeltaClasses(deltaClasses);
            }
        }
    }

    public Path getRulesFile() {
        return rulesFile;
    }

    public CompiledRuleSet getActiveRuleSet() {
        return activeRuleSet;
    }

    public long getReloadCount() {
        return reloadCount.get();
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
                .with(new AgentBuilder.RedefinitionStrategy.DiscoveryStrategy() {
                    @Override
                    public Iterable<Iterable<Class<?>>> resolve(Instrumentation inst) {
                        return Collections.emptyList();
                    }
                })
                .with(AgentBuilder.InitializationStrategy.NoOp.INSTANCE)
                .with(AgentBuilder.TypeStrategy.Default.REDEFINE)
                .with(createErrorLoggingListener())
                .ignore(createIgnoreMatcher())
                .type(combinedTypeMatcher)
                .transform(new AgentBuilder.Transformer() {
                    @Override
                    public DynamicType.Builder<?> transform(
                            DynamicType.Builder<?> builder,
                            TypeDescription typeDescription,
                            ClassLoader classLoader,
                            JavaModule module,
                            ProtectionDomain protectionDomain) {
                        Set<String> methodNames = collectMatchedMethodNames(typeDescription, targetSpecs);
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
                    }
                })
                .installOn(instrumentation);
    }

    private List<Class<?>> collectDeltaClasses(
            Set<TargetMatcherSpec> oldTargetSpecs,
            Set<TargetMatcherSpec> newTargetSpecs) {
        List<Class<?>> delta = new ArrayList<Class<?>>();
        Class<?>[] loadedClasses = instrumentation.getAllLoadedClasses();
        for (Class<?> loaded : loadedClasses) {
            if (!instrumentation.isModifiableClass(loaded) || isIgnoredClass(loaded)) {
                continue;
            }
            Set<String> oldMethods = matchedMethodNames(loaded, oldTargetSpecs);
            Set<String> newMethods = matchedMethodNames(loaded, newTargetSpecs);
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
        List<String> succeeded = new ArrayList<String>(deltaClasses.size());
        try {
            instrumentation.retransformClasses(deltaClasses.toArray(new Class<?>[0]));
            for (Class<?> clazz : deltaClasses) {
                succeeded.add(clazz.getName());
            }
            retransformationCount.addAndGet(succeeded.size());
            return succeeded;
        } catch (Throwable batchFailure) {
            LOGGER.log(
                    Level.WARNING,
                    "Batch retransformation failed; falling back to per-class retransformation",
                    batchFailure);
            for (Class<?> clazz : deltaClasses) {
                try {
                    instrumentation.retransformClasses(clazz);
                    succeeded.add(clazz.getName());
                    retransformationCount.incrementAndGet();
                } catch (Throwable singleFailure) {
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
        Set<TargetMatcherSpec> specs = new LinkedHashSet<TargetMatcherSpec>();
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
            TypeDescription typeDescription,
            Set<TargetMatcherSpec> targetSpecs) {
        Set<String> methodNames = new LinkedHashSet<String>();
        String typeName = typeDescription.getName();
        for (TargetMatcherSpec spec : targetSpecs) {
            boolean matches = spec.matchesClassName(typeName);
            if (!matches && spec.hasSupertype()) {
                matches = ElementMatchers.hasSuperType(ElementMatchers.named(spec.getSupertype()))
                        .matches(typeDescription);
            }
            if (matches) {
                methodNames.add(spec.getMethod());
            }
        }
        return methodNames;
    }

    private static Set<String> matchedMethodNames(Class<?> loaded, Set<TargetMatcherSpec> targetSpecs) {
        if (targetSpecs.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> methodNames = new LinkedHashSet<String>();
        String className = loaded.getName();
        for (TargetMatcherSpec spec : targetSpecs) {
            boolean matches = spec.matchesClassName(className);
            if (!matches && spec.hasSupertype()) {
                matches = MatchingRuleRegistry.hasSupertype(loaded, spec.getSupertype());
            }
            if (matches) {
                methodNames.add(spec.getMethod());
            }
        }
        return methodNames;
    }

    private static ElementMatcher.Junction<TypeDescription> createIgnoreMatcher() {
        return ElementMatchers.nameStartsWith("io.byterules.agent.")
                .or(ElementMatchers.nameStartsWith("io.byterules.shaded."))
                .or(ElementMatchers.nameStartsWith("io.byterules.bootstrap."))
                .or(ElementMatchers.nameStartsWith("net.bytebuddy."))
                .or(ElementMatchers.nameStartsWith("jdk.internal.reflect."))
                .or(ElementMatchers.nameStartsWith("sun.reflect."))
                .or(ElementMatchers.isSynthetic());
    }

    private static boolean isIgnoredClass(Class<?> clazz) {
        if (clazz == null || clazz.isArray() || clazz.isPrimitive() || clazz.isSynthetic()) {
            return true;
        }
        String name = clazz.getName();
        if (name.startsWith("io.byterules.agent.")
                || name.startsWith("io.byterules.shaded.")
                || name.startsWith("io.byterules.bootstrap.")
                || name.startsWith("net.bytebuddy.")
                || name.startsWith("jdk.internal.reflect.")
                || name.startsWith("sun.reflect.")
                || name.contains("$$ByteBuddy$$")
                || name.contains("$ByteBuddy$")) {
            return true;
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
