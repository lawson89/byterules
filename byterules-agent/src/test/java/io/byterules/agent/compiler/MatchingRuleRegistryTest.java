package io.byterules.agent.compiler;

import io.byterules.agent.TestResources;
import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleSet;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleBundle;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleDispatcher;
import io.byterules.bootstrap.RuleHandler;
import org.codehaus.janino.SimpleCompiler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchingRuleRegistryTest {

    public interface ServiceContract {
        String execute(String input);
    }

    public static class BaseService implements ServiceContract {
        @Override
        public String execute(String input) {
            return input;
        }
    }

    public static final class OrderService extends BaseService {
        @Override
        public String execute(String input) {
            return "order:" + input;
        }
    }

    public static class ParentTarget implements ServiceContract {
        @Override
        public String execute(String input) {
            return "parent:" + input;
        }
    }

    public static final class ChildTarget extends ParentTarget {
    }

    @Test
    void resolvesExactSupertypeAndOverloadInDeterministicOrder(@TempDir Path tempDir) throws Exception {
        String toml = TestResources.readString("fixtures/compiler/registry/bundle.toml");

        BundleLoader loader = new BundleLoader();
        RuleBundle bundle = loader.parseBundle(toml, tempDir, false);
        BundleSet bundleSet = new BundleSet(Collections.singletonList(bundle));
        RuleSetCompiler compiler = new RuleSetCompiler();
        CompiledRuleSet ruleSet = compiler.compile(bundleSet, null, false);

        assertFalse(ruleSet.getRegistry().isEmpty());
        OrderService instance = new OrderService();
        List<String> audits = new ArrayList<>();
        InvocationContext ctx = new InvocationContext(
                OrderService.class.getName() + ".execute",
                instance,
                new Object[]{"hello"},
                null,
                null,
                audits::add);

        String matchingKey = OrderService.class.getName() + "#execute(java.lang.String)";
        List<RuleHandler> resolved = ruleSet.getRegistry().resolveHandlers(
                matchingKey,
                OrderService.class);
        assertEquals(3, resolved.size());

        List<RuleHandler> cached = ruleSet.getRegistry().resolveHandlers(
                matchingKey,
                OrderService.class);
        assertEquals(3, cached.size());

        for (RuleHandler handler : resolved) {
            try {
                RuleDispatcher.invokeEnter(handler, ctx);
            } catch (Throwable t) {
                throw new AssertionError(t);
            }
        }
        assertEquals(3, audits.size());
        assertTrue(audits.get(0).endsWith("] exact"));
        assertTrue(audits.get(1).endsWith("] supertype"));
        assertTrue(audits.get(2).endsWith("] overload"));

        List<RuleHandler> otherOverload = ruleSet.getRegistry().resolveHandlers(
                OrderService.class.getName() + "#execute(int)",
                OrderService.class);
        assertEquals(2, otherOverload.size());
    }

    @Test
    void matchesOverloadsStaticTargetClassAndIsolatesClassLoaders() throws Exception {
        TargetMatcherSpec oneArg = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()),
                null, "execute", Collections.singletonList("java.lang.String"));
        TargetMatcherSpec twoArgExact = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()),
                null, "execute", Arrays.asList("java.lang.String", "int"));
        TargetMatcherSpec supertypeStatic = new TargetMatcherSpec(
                Collections.emptyList(),
                ServiceContract.class.getName(),
                "staticOp", null);

        List<CompiledRule> compiled = new ArrayList<>();
        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "b", "B", "1.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());
        RuleHandler h1 = new RuleHandler() {};
        RuleHandler h2 = new RuleHandler() {};
        RuleHandler hStatic = new RuleHandler() {};

        compiled.add(new CompiledRule(meta, new RuleDefinition(
                "b", "r1", true, oneArg, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                HandlerSource.jexlExpr("true")), h1));
        compiled.add(new CompiledRule(meta, new RuleDefinition(
                "b", "r2", true, twoArgExact, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                HandlerSource.jexlExpr("true")), h2));
        compiled.add(new CompiledRule(meta, new RuleDefinition(
                "b", "r3", true, supertypeStatic, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                HandlerSource.jexlExpr("true")), hStatic));

        MatchingRuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(compiled);

        List<RuleHandler> staticMatched = registry.resolveHandlers(
                OrderService.class.getName() + "#staticOp()", OrderService.class);
        assertEquals(Collections.singletonList(hStatic), staticMatched);

        List<RuleHandler> oneArgMatched = registry.resolveHandlers(
                BaseService.class.getName() + "#execute(java.lang.String)",
                BaseService.class);
        assertEquals(Collections.singletonList(h1), oneArgMatched);

        List<RuleHandler> twoArgMatched = registry.resolveHandlers(
                BaseService.class.getName() + "#execute(java.lang.String,int)",
                BaseService.class);
        assertEquals(Collections.singletonList(h2), twoArgMatched);

        assertTrue(registry.resolveHandlers(
                BaseService.class.getName() + "#execute(java.lang.String,long)",
                BaseService.class).isEmpty());

        // Multi-ClassLoader isolation: same class name 'dynamic.SameNameTarget' in two ClassLoaders
        SimpleCompiler c1 = new SimpleCompiler();
        c1.setParentClassLoader(MatchingRuleRegistryTest.class.getClassLoader());
        c1.cook("SameNameTarget.java",
                "package dynamic; public class SameNameTarget implements "
                        + ServiceContract.class.getName().replace('$', '.')
                        + " { public String execute(String s) { return s; } public static void staticOp() {} }");
        Class<?> clsWithSupertype = c1.getClassLoader().loadClass("dynamic.SameNameTarget");

        SimpleCompiler c2 = new SimpleCompiler();
        c2.setParentClassLoader(MatchingRuleRegistryTest.class.getClassLoader());
        c2.cook("SameNameTarget.java",
                "package dynamic; public class SameNameTarget { public static void staticOp() {} }");
        Class<?> clsWithoutSupertype = c2.getClassLoader().loadClass("dynamic.SameNameTarget");

        assertEquals(1, registry.resolveHandlers("dynamic.SameNameTarget#staticOp()", clsWithSupertype).size());
        assertEquals(0, registry.resolveHandlers("dynamic.SameNameTarget#staticOp()", clsWithoutSupertype).size());

        // Params-only registry without supertype matchers (targetClass == null resolvedCache path)
        String missingClassName = "com.example.doesnotexist.MissingOverloadTarget";
        TargetMatcherSpec zeroArgMissing = new TargetMatcherSpec(
                Collections.singletonList(missingClassName),
                null, "execute", Collections.emptyList());
        TargetMatcherSpec oneArgMissing = new TargetMatcherSpec(
                Collections.singletonList(missingClassName),
                null, "execute", Collections.singletonList("java.lang.String"));
        TargetMatcherSpec twoArgMissing = new TargetMatcherSpec(
                Collections.singletonList(missingClassName),
                null, "execute", Arrays.asList("java.lang.String", "int"));

        RuleHandler h0 = new RuleHandler() {};
        MatchingRuleRegistry paramsOnlyRegistry = MatchingRuleRegistry.fromCompiledRules(Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "params-only", "r0", true, zeroArgMissing, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), h0),
                new CompiledRule(meta, new RuleDefinition(
                        "params-only", "r1", true, oneArgMissing, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), h1),
                new CompiledRule(meta, new RuleDefinition(
                        "params-only", "r2", true, twoArgMissing, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), h2)));

        assertEquals(Collections.singletonList(h0),
                paramsOnlyRegistry.resolveHandlers(missingClassName + "#execute()", null));
        assertEquals(Collections.singletonList(h1),
                paramsOnlyRegistry.resolveHandlers(missingClassName + "#execute(java.lang.String)", null));
        assertEquals(Collections.singletonList(h2),
                paramsOnlyRegistry.resolveHandlers(missingClassName + "#execute(java.lang.String,int)", null));
        assertTrue(paramsOnlyRegistry.resolveHandlers(missingClassName + "#execute(int)", null).isEmpty());
        assertTrue(paramsOnlyRegistry.resolveHandlers(missingClassName + "#execute(java.lang.String,long)", null).isEmpty());
    }

    @Test
    void resolvesMultiMethodTargetsViaDirectAndDynamicPaths() {
        TargetMatcherSpec directMulti = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()),
                null, Arrays.asList("execute", "query", "update"), null);
        TargetMatcherSpec supertypeMulti = new TargetMatcherSpec(
                Collections.emptyList(),
                ServiceContract.class.getName(),
                Arrays.asList("execute", "update"), null);

        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "b", "B", "1.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());
        RuleHandler hDirect = new RuleHandler() {};
        RuleHandler hSuper = new RuleHandler() {};

        MatchingRuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "b", "r1", true, directMulti, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), hDirect),
                new CompiledRule(meta, new RuleDefinition(
                        "b", "r2", true, supertypeMulti, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), hSuper)));

        assertEquals(Arrays.asList(hDirect, hSuper),
                registry.resolveHandlers(BaseService.class.getName() + "#execute", BaseService.class));
        assertEquals(Collections.singletonList(hDirect),
                registry.resolveHandlers(BaseService.class.getName() + "#query", BaseService.class));
        assertEquals(Arrays.asList(hDirect, hSuper),
                registry.resolveHandlers(BaseService.class.getName() + "#update", BaseService.class));
        assertTrue(registry.resolveHandlers(BaseService.class.getName() + "#other", BaseService.class).isEmpty());
    }

    @Test
    void perInstanceWeakHashMapDoesNotPinRetiredRegistriesOrHandlerClassLoaders() throws Exception {
        WeakReference<?>[] retiredRefs = createAndResolveDynamicRegistry();
        WeakReference<?> retiredRegistryRef = retiredRefs[0];
        WeakReference<?> retiredHandlerLoaderRef = retiredRefs[1];

        // Bounded GC check BEFORE creating any second registry on BaseService.class
        boolean collected = false;
        for (int i = 0; i < 20; i++) {
            System.gc();
            if (retiredRegistryRef.get() == null && retiredHandlerLoaderRef.get() == null) {
                collected = true;
                break;
            }
            Thread.sleep(25L);
        }
        assertTrue(retiredRegistryRef.get() == null, "Retired MatchingRuleRegistry should be eligible for GC");
        assertTrue(retiredHandlerLoaderRef.get() == null, "Retired handler ClassLoader should be eligible for GC");
        assertTrue(collected);

        // Reloading with a new registry on the same target class resolves cleanly
        TargetMatcherSpec supertypeTarget = new TargetMatcherSpec(
                Collections.emptyList(),
                ServiceContract.class.getName(),
                "execute", null);
        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "b2", "B2", "2.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());
        RuleHandler latestHandler = new RuleHandler() {};
        MatchingRuleRegistry latestRegistry = MatchingRuleRegistry.fromCompiledRules(Collections.singletonList(
                new CompiledRule(meta, new RuleDefinition(
                        "b2", "r2", true, supertypeTarget, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), latestHandler)));
        assertEquals(Collections.singletonList(latestHandler),
                latestRegistry.resolveHandlers(BaseService.class.getName() + "#execute", BaseService.class));
    }

    private WeakReference<?>[] createAndResolveDynamicRegistry() throws Exception {
        SimpleCompiler handlerCompiler = new SimpleCompiler();
        handlerCompiler.setParentClassLoader(MatchingRuleRegistryTest.class.getClassLoader());
        handlerCompiler.cook(
                "TempHandler.java",
                "import io.byterules.bootstrap.RuleHandler; public class TempHandler implements RuleHandler {}");
        ClassLoader handlerClassLoader = handlerCompiler.getClassLoader();
        Class<?> handlerClass = handlerClassLoader.loadClass("TempHandler");
        RuleHandler handler = (RuleHandler) handlerClass.getDeclaredConstructor().newInstance();

        TargetMatcherSpec supertypeTarget = new TargetMatcherSpec(
                Collections.emptyList(),
                ServiceContract.class.getName(),
                "execute", null);
        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "b1", "B1", "1.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());
        MatchingRuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(Collections.singletonList(
                new CompiledRule(meta, new RuleDefinition(
                        "b1", "r1", true, supertypeTarget, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), handler)));
        assertEquals(Collections.singletonList(handler),
                registry.resolveHandlers(BaseService.class.getName() + "#execute", BaseService.class));
        return new WeakReference<?>[]{new WeakReference<>(registry), new WeakReference<>(handlerClassLoader)};
    }

    @Test
    void classesMatcherUsesDeclaringClassConsistentlyOnFastAndSlowPaths() {
        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "parity", "Parity", "1.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());

        TargetMatcherSpec childOnly = new TargetMatcherSpec(
                Collections.singletonList(ChildTarget.class.getName()), null, "execute");
        TargetMatcherSpec parentOnly = new TargetMatcherSpec(
                Collections.singletonList(ParentTarget.class.getName()), null, "execute");
        TargetMatcherSpec contractSuper = new TargetMatcherSpec(
                Collections.emptyList(), ServiceContract.class.getName(), "execute");
        TargetMatcherSpec unrelatedParams = new TargetMatcherSpec(
                Collections.singletonList("com.example.Unrelated"),
                null, "other", Collections.singletonList("int"));

        RuleHandler hChild = new RuleHandler() {};
        RuleHandler hParent = new RuleHandler() {};
        RuleHandler hSuper = new RuleHandler() {};
        RuleHandler hUnrelated = new RuleHandler() {};

        List<CompiledRule> fastRules = Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "parity", "child", true, childOnly, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "c",
                        HandlerSource.jexlExpr("true")), hChild),
                new CompiledRule(meta, new RuleDefinition(
                        "parity", "parent", true, parentOnly, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "p",
                        HandlerSource.jexlExpr("true")), hParent));
        MatchingRuleRegistry fastRegistry = MatchingRuleRegistry.fromCompiledRules(fastRules);

        List<CompiledRule> slowRules = Arrays.asList(
                fastRules.get(0),
                fastRules.get(1),
                new CompiledRule(meta, new RuleDefinition(
                        "parity", "super", true, contractSuper, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "s",
                        HandlerSource.jexlExpr("true")), hSuper),
                new CompiledRule(meta, new RuleDefinition(
                        "parity", "unrelated", true, unrelatedParams, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "u",
                        HandlerSource.jexlExpr("true")), hUnrelated));
        MatchingRuleRegistry slowRegistry = MatchingRuleRegistry.fromCompiledRules(slowRules);

        String inheritedTargetKey = ParentTarget.class.getName() + "#execute";

        assertEquals(Collections.singletonList(hParent),
                fastRegistry.resolveHandlers(inheritedTargetKey, ParentTarget.class));
        assertEquals(Arrays.asList(hParent, hSuper),
                slowRegistry.resolveHandlers(inheritedTargetKey, ParentTarget.class));
    }

    @Test
    void phasePartitionedResolutionWorksAcrossAllThreeTiers() {
        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "phase", "Phase", "1.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());

        RuleHandler hEnter = new RuleHandler() {};
        RuleHandler hBoth = new RuleHandler() {};
        RuleHandler hExit = new RuleHandler() {};
        RuleHandler hExitOnly = new RuleHandler() {};

        // Tier 1: direct fast-path (no supertype, no params)
        TargetMatcherSpec directMixed = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()), null, "execute");
        TargetMatcherSpec directExitOnly = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()), null, "exitOnly");
        MatchingRuleRegistry tier1 = MatchingRuleRegistry.fromCompiledRules(Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "e1", true, directMixed, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "e1",
                        HandlerSource.jexlExpr("true")), hEnter),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "b1", true, directMixed, RuleWhen.BOTH, RuleMode.SECURITY, RuleAction.AUDIT, "b1",
                        HandlerSource.jexlExpr("true")), hBoth),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "x1", true, directMixed, RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.AUDIT, "x1",
                        HandlerSource.jexlExpr("true")), hExit),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "xo", true, directExitOnly, RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.AUDIT, "xo",
                        HandlerSource.jexlExpr("true")), hExitOnly)));

        String execKey = BaseService.class.getName() + "#execute";
        assertEquals(Arrays.asList(hEnter, hBoth, hExit), tier1.resolveHandlers(execKey, BaseService.class));
        assertEquals(Arrays.asList(hEnter, hBoth), tier1.resolveHandlers(execKey, BaseService.class, false));
        assertEquals(Arrays.asList(hBoth, hExit), tier1.resolveHandlers(execKey, BaseService.class, true));

        String exitOnlyKey = BaseService.class.getName() + "#exitOnly";
        assertEquals(Collections.emptyList(), tier1.resolveHandlers(exitOnlyKey, BaseService.class, false));
        assertEquals(Collections.singletonList(hExitOnly), tier1.resolveHandlers(exitOnlyKey, BaseService.class, true));

        // Tier 2: params-only resolvedCache
        TargetMatcherSpec paramsMixed = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()),
                null, "execute", Collections.singletonList("java.lang.String"));
        TargetMatcherSpec paramsExitOnly = new TargetMatcherSpec(
                Collections.singletonList(BaseService.class.getName()),
                null, "exitOnly", Collections.singletonList("int"));
        MatchingRuleRegistry tier2 = MatchingRuleRegistry.fromCompiledRules(Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "e2", true, paramsMixed, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "e2",
                        HandlerSource.jexlExpr("true")), hEnter),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "b2", true, paramsMixed, RuleWhen.BOTH, RuleMode.SECURITY, RuleAction.AUDIT, "b2",
                        HandlerSource.jexlExpr("true")), hBoth),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "x2", true, paramsMixed, RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.AUDIT, "x2",
                        HandlerSource.jexlExpr("true")), hExit),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "xo2", true, paramsExitOnly, RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.AUDIT, "xo2",
                        HandlerSource.jexlExpr("true")), hExitOnly)));

        String execStrKey = BaseService.class.getName() + "#execute(java.lang.String)";
        assertEquals(Arrays.asList(hEnter, hBoth, hExit), tier2.resolveHandlers(execStrKey, null));
        assertEquals(Arrays.asList(hEnter, hBoth), tier2.resolveHandlers(execStrKey, null, false));
        assertEquals(Arrays.asList(hBoth, hExit), tier2.resolveHandlers(execStrKey, null, true));
        assertEquals(Collections.emptyList(),
                tier2.resolveHandlers(BaseService.class.getName() + "#exitOnly(int)", null, false));
        assertEquals(Collections.singletonList(hExitOnly),
                tier2.resolveHandlers(BaseService.class.getName() + "#exitOnly(int)", null, true));

        // Tier 3: supertype perClassCaches
        TargetMatcherSpec superMixed = new TargetMatcherSpec(
                Collections.emptyList(), ServiceContract.class.getName(), "execute");
        TargetMatcherSpec superEnterOnly = new TargetMatcherSpec(
                Collections.emptyList(), ServiceContract.class.getName(), "enterOnly");
        MatchingRuleRegistry tier3 = MatchingRuleRegistry.fromCompiledRules(Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "e3", true, superMixed, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "e3",
                        HandlerSource.jexlExpr("true")), hEnter),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "b3", true, superMixed, RuleWhen.BOTH, RuleMode.SECURITY, RuleAction.AUDIT, "b3",
                        HandlerSource.jexlExpr("true")), hBoth),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "x3", true, superMixed, RuleWhen.EXIT, RuleMode.SECURITY, RuleAction.AUDIT, "x3",
                        HandlerSource.jexlExpr("true")), hExit),
                new CompiledRule(meta, new RuleDefinition(
                        "phase", "eo3", true, superEnterOnly, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "eo3",
                        HandlerSource.jexlExpr("true")), hEnter)));

        String orderKey = OrderService.class.getName() + "#execute";
        assertEquals(Arrays.asList(hEnter, hBoth, hExit), tier3.resolveHandlers(orderKey, OrderService.class));
        assertEquals(Arrays.asList(hEnter, hBoth), tier3.resolveHandlers(orderKey, OrderService.class, false));
        assertEquals(Arrays.asList(hBoth, hExit), tier3.resolveHandlers(orderKey, OrderService.class, true));
        assertEquals(Collections.singletonList(hEnter),
                tier3.resolveHandlers(OrderService.class.getName() + "#enterOnly", OrderService.class, false));
        assertEquals(Collections.emptyList(),
                tier3.resolveHandlers(OrderService.class.getName() + "#enterOnly", OrderService.class, true));
    }
}