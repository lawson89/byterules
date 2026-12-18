package io.byterules.agent.compiler;

import io.byterules.agent.config.BundleLoader;
import io.byterules.agent.config.BundleSet;
import io.byterules.agent.config.RuleBundle;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.RuleHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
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
    }

    @Test
    void resolvesExactSupertypeAndRegexInDeterministicOrder(@TempDir Path tempDir) {
        String toml = String.join("\n",
                "[bundle]",
                "id = 'io.byterules.registry.test'",
                "name = 'Registry Test'",
                "version = '1.0.0'",
                "",
                "[[rules]]",
                "id = 'rule-1-exact'",
                "classes = ['" + OrderService.class.getName() + "']",
                "method = 'execute'",
                "expr = 'ctx.audit(\"exact\")'",
                "",
                "[[rules]]",
                "id = 'rule-2-supertype'",
                "supertype = '" + ServiceContract.class.getName() + "'",
                "method = 'execute'",
                "expr = 'ctx.audit(\"supertype\")'",
                "",
                "[[rules]]",
                "id = 'rule-3-regex'",
                "class_regex = '.*\\$OrderService$'",
                "method = 'execute'",
                "expr = 'ctx.audit(\"regex\")'"
        );

        BundleLoader loader = new BundleLoader();
        RuleBundle bundle = loader.parseBundle(toml, tempDir, false);
        BundleSet bundleSet = new BundleSet(Collections.singletonList(bundle), false);
        RuleSetCompiler compiler = new RuleSetCompiler();
        CompiledRuleSet ruleSet = compiler.compile(bundleSet, null, false);

        assertFalse(ruleSet.getRegistry().isEmpty());
        OrderService instance = new OrderService();
        List<String> audits = new ArrayList<String>();
        InvocationContext ctx = new InvocationContext(
                OrderService.class.getName() + ".execute",
                instance,
                new Object[]{"hello"},
                null,
                null,
                audits::add);

        List<RuleHandler> resolved = ruleSet.getRegistry().resolveHandlers(
                BaseService.class.getName() + "#execute",
                ctx);
        assertEquals(3, resolved.size());

        List<RuleHandler> cached = ruleSet.getRegistry().resolveHandlers(
                BaseService.class.getName() + "#execute",
                ctx);
        assertEquals(3, cached.size());

        for (RuleHandler handler : resolved) {
            try {
                handler.onEnter(ctx);
            } catch (Throwable t) {
                throw new AssertionError(t);
            }
        }
        assertEquals(3, audits.size());
        assertTrue(audits.get(0).endsWith("] exact"));
        assertTrue(audits.get(1).endsWith("] supertype"));
        assertTrue(audits.get(2).endsWith("] regex"));
    }

    @Test
    void hasSupertypeWalksClassesAndInterfaces() {
        assertTrue(MatchingRuleRegistry.hasSupertype(OrderService.class, BaseService.class.getName()));
        assertTrue(MatchingRuleRegistry.hasSupertype(OrderService.class, ServiceContract.class.getName()));
        assertFalse(MatchingRuleRegistry.hasSupertype(OrderService.class, Runnable.class.getName()));
        assertFalse(MatchingRuleRegistry.hasSupertype(null, ServiceContract.class.getName()));
    }
}