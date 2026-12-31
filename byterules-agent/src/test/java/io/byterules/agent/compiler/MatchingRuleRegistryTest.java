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
        BundleSet bundleSet = new BundleSet(Collections.singletonList(bundle), false);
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
    void hasSupertypeWalksClassesAndInterfaces() {
        assertTrue(MatchingRuleRegistry.hasSupertype(OrderService.class, BaseService.class.getName()));
        assertTrue(MatchingRuleRegistry.hasSupertype(OrderService.class, ServiceContract.class.getName()));
        assertFalse(MatchingRuleRegistry.hasSupertype(OrderService.class, Runnable.class.getName()));
        assertFalse(MatchingRuleRegistry.hasSupertype(null, ServiceContract.class.getName()));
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
    void resolvesAndCachesParamsOnlyRulesWithoutSupertypeMatchers() {
        String missingClassName = "com.example.doesnotexist.MissingOverloadTarget";
        TargetMatcherSpec zeroArg = new TargetMatcherSpec(
                Collections.singletonList(missingClassName),
                null, "execute", Collections.emptyList());
        TargetMatcherSpec oneArg = new TargetMatcherSpec(
                Collections.singletonList(missingClassName),
                null, "execute", Collections.singletonList("java.lang.String"));
        TargetMatcherSpec twoArgExact = new TargetMatcherSpec(
                Collections.singletonList(missingClassName),
                null, "execute", Arrays.asList("java.lang.String", "int"));

        io.byterules.agent.config.BundleMetadata meta = new io.byterules.agent.config.BundleMetadata(
                "params-only", "ParamsOnly", "1.0.0", null, null, null, null, null, null, null, null, null, null,
                true, RuleMode.SECURITY, RuleAction.AUDIT, Collections.emptyList());
        RuleHandler h0 = new RuleHandler() {};
        RuleHandler h1 = new RuleHandler() {};
        RuleHandler h2 = new RuleHandler() {};

        MatchingRuleRegistry registry = MatchingRuleRegistry.fromCompiledRules(Arrays.asList(
                new CompiledRule(meta, new RuleDefinition(
                        "params-only", "r0", true, zeroArg, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), h0),
                new CompiledRule(meta, new RuleDefinition(
                        "params-only", "r1", true, oneArg, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), h1),
                new CompiledRule(meta, new RuleDefinition(
                        "params-only", "r2", true, twoArgExact, RuleWhen.ENTRY, RuleMode.SECURITY, RuleAction.AUDIT, "m",
                        HandlerSource.jexlExpr("true")), h2)));

        String zeroArgKey = missingClassName + "#execute()";
        String oneArgKey = missingClassName + "#execute(java.lang.String)";
        String twoArgKey = missingClassName + "#execute(java.lang.String,int)";
        String nonMatchingIntKey = missingClassName + "#execute(int)";
        String nonMatchingLongKey = missingClassName + "#execute(java.lang.String,long)";

        assertEquals(Collections.singletonList(h0), registry.resolveHandlers(zeroArgKey, null));
        assertEquals(Collections.singletonList(h0), registry.resolveHandlers(zeroArgKey, null));

        assertEquals(Collections.singletonList(h1), registry.resolveHandlers(oneArgKey, null));
        assertEquals(Collections.singletonList(h1), registry.resolveHandlers(oneArgKey, null));

        assertEquals(Collections.singletonList(h2), registry.resolveHandlers(twoArgKey, null));
        assertEquals(Collections.singletonList(h2), registry.resolveHandlers(twoArgKey, null));

        assertTrue(registry.resolveHandlers(nonMatchingIntKey, null).isEmpty());
        assertTrue(registry.resolveHandlers(nonMatchingIntKey, null).isEmpty());
        assertTrue(registry.resolveHandlers(nonMatchingLongKey, null).isEmpty());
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
}