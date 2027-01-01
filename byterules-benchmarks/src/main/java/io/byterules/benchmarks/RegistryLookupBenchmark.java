package io.byterules.benchmarks;

import io.byterules.agent.compiler.CompiledRule;
import io.byterules.agent.compiler.MatchingRuleRegistry;
import io.byterules.agent.config.BundleMetadata;
import io.byterules.agent.config.HandlerSource;
import io.byterules.agent.config.RuleAction;
import io.byterules.agent.config.RuleDefinition;
import io.byterules.agent.config.RuleMode;
import io.byterules.agent.config.RuleWhen;
import io.byterules.agent.config.TargetMatcherSpec;
import io.byterules.bootstrap.RuleHandler;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * JMH benchmark suite measuring single-threaded and contended Tier 1, Tier 2, and Tier 3 lookup
 * latencies in {@link MatchingRuleRegistry}.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(value = 1, jvmArgsAppend = {"-XX:+IgnoreUnrecognizedVMOptions", "-XX:+EnableDynamicAgentLoading"})
public class RegistryLookupBenchmark {

    private static final int RULES_PER_TIER = 16;
    private static final RuleHandler NO_OP_HANDLER = new RuleHandler() {
    };

    private static final String TIER1_HIT_KEY = "com.example.service.Service7#execute(java.lang.String,int)";
    private static final String TIER1_MISS_KEY = "com.example.service.UnmatchedService#execute(java.lang.String,int)";

    private static final String TIER2_HIT_KEY = "com.example.overload.Overloaded7#charge(java.lang.String,int)";
    private static final String TIER2_MISS_KEY = "com.example.overload.Overloaded7#charge(java.lang.String,long)";

    private static final String TIER3_HIT_KEY = ConcreteStripeGateway.class.getName() + "#authorize(java.lang.String,int)";
    private static final String TIER3_MISS_KEY = UnmatchedService.class.getName() + "#other(java.lang.String,int)";

    private MatchingRuleRegistry tier1ExactRegistry;
    private MatchingRuleRegistry tier2ParamsRegistry;
    private MatchingRuleRegistry tier3SupertypeRegistry;

    /** Initializes Tier 1, Tier 2, and Tier 3 {@link MatchingRuleRegistry} instances. */
    @Setup(Level.Trial)
    public void setUp() {
        BundleMetadata bundle = new BundleMetadata(
                "io.byterules.bench.registry",
                "Registry Lookup Benchmark",
                "1.0.0",
                "Benchmark fixture bundle",
                "benchmark",
                Collections.<String>emptyList(),
                "ByteRules",
                null,
                "Apache-2.0",
                null,
                null,
                null,
                null,
                true,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                Collections.<String>emptyList());

        tier1ExactRegistry = buildTier1Registry(bundle);
        tier2ParamsRegistry = buildTier2Registry(bundle);
        tier3SupertypeRegistry = buildTier3Registry(bundle);

        // Pre-warm Tier 2 and Tier 3 caches once so benchmarks measure steady-state lookup cost.
        tier2ParamsRegistry.resolveHandlers(TIER2_HIT_KEY, Object.class, false);
        tier2ParamsRegistry.resolveHandlers(TIER2_MISS_KEY, Object.class, false);
        tier3SupertypeRegistry.resolveHandlers(TIER3_HIT_KEY, ConcreteStripeGateway.class, false);
        tier3SupertypeRegistry.resolveHandlers(TIER3_MISS_KEY, UnmatchedService.class, false);
    }

    /** Benchmarks a Tier 1 exact class/method cache hit. */
    @Benchmark
    public List<RuleHandler> tier1ExactClassHit() {
        return tier1ExactRegistry.resolveHandlers(TIER1_HIT_KEY, Object.class, false);
    }

    /** Benchmarks a Tier 1 exact class/method miss. */
    @Benchmark
    public List<RuleHandler> tier1ExactClassMiss() {
        return tier1ExactRegistry.resolveHandlers(TIER1_MISS_KEY, Object.class, false);
    }

    /** Benchmarks a Tier 2 parameter-descriptor cache hit. */
    @Benchmark
    public List<RuleHandler> tier2ParamsDescriptorHit() {
        return tier2ParamsRegistry.resolveHandlers(TIER2_HIT_KEY, Object.class, false);
    }

    /** Benchmarks a Tier 2 parameter-descriptor miss. */
    @Benchmark
    public List<RuleHandler> tier2ParamsDescriptorMiss() {
        return tier2ParamsRegistry.resolveHandlers(TIER2_MISS_KEY, Object.class, false);
    }

    /** Benchmarks a Tier 3 supertype cache hit. */
    @Benchmark
    public List<RuleHandler> tier3SupertypeHit() {
        return tier3SupertypeRegistry.resolveHandlers(TIER3_HIT_KEY, ConcreteStripeGateway.class, false);
    }

    /** Benchmarks a Tier 3 supertype miss. */
    @Benchmark
    public List<RuleHandler> tier3SupertypeMiss() {
        return tier3SupertypeRegistry.resolveHandlers(TIER3_MISS_KEY, UnmatchedService.class, false);
    }

    /** Benchmarks a multi-threaded contended Tier 1 exact class/method hit. */
    @Benchmark
    @Threads(8)
    public List<RuleHandler> tier1ExactClassHitContended() {
        return tier1ExactRegistry.resolveHandlers(TIER1_HIT_KEY, Object.class, false);
    }

    /** Benchmarks a multi-threaded contended Tier 2 parameter-descriptor hit. */
    @Benchmark
    @Threads(8)
    public List<RuleHandler> tier2ParamsDescriptorHitContended() {
        return tier2ParamsRegistry.resolveHandlers(TIER2_HIT_KEY, Object.class, false);
    }

    /** Benchmarks a multi-threaded contended Tier 3 supertype hit. */
    @Benchmark
    @Threads(8)
    public List<RuleHandler> tier3SupertypeHitContended() {
        return tier3SupertypeRegistry.resolveHandlers(TIER3_HIT_KEY, ConcreteStripeGateway.class, false);
    }

    private static MatchingRuleRegistry buildTier1Registry(BundleMetadata bundle) {
        List<CompiledRule> rules = new ArrayList<CompiledRule>(RULES_PER_TIER);
        for (int i = 0; i < RULES_PER_TIER; i++) {
            TargetMatcherSpec target = new TargetMatcherSpec(
                    Collections.singletonList("com.example.service.Service" + i),
                    null,
                    "execute");
            rules.add(createRule(bundle, "tier1-" + i, target));
        }
        return MatchingRuleRegistry.fromCompiledRules(rules);
    }

    private static MatchingRuleRegistry buildTier2Registry(BundleMetadata bundle) {
        List<CompiledRule> rules = new ArrayList<CompiledRule>(RULES_PER_TIER);
        List<String> params = Arrays.asList("java.lang.String", "int");
        for (int i = 0; i < RULES_PER_TIER; i++) {
            TargetMatcherSpec target = new TargetMatcherSpec(
                    Collections.singletonList("com.example.overload.Overloaded" + i),
                    null,
                    "charge",
                    params);
            rules.add(createRule(bundle, "tier2-" + i, target));
        }
        return MatchingRuleRegistry.fromCompiledRules(rules);
    }

    private static MatchingRuleRegistry buildTier3Registry(BundleMetadata bundle) {
        List<CompiledRule> rules = new ArrayList<CompiledRule>(RULES_PER_TIER);
        TargetMatcherSpec gatewayTarget = new TargetMatcherSpec(
                null,
                AuditableGateway.class.getName(),
                "authorize");
        rules.add(createRule(bundle, "tier3-gateway", gatewayTarget));
        for (int i = 1; i < RULES_PER_TIER; i++) {
            TargetMatcherSpec target = new TargetMatcherSpec(
                    Collections.singletonList("com.example.other.OtherService" + i),
                    null,
                    "invoke");
            rules.add(createRule(bundle, "tier3-other-" + i, target));
        }
        return MatchingRuleRegistry.fromCompiledRules(rules);
    }

    private static CompiledRule createRule(BundleMetadata bundle, String ruleId, TargetMatcherSpec target) {
        RuleDefinition definition = new RuleDefinition(
                bundle.getId(),
                ruleId,
                true,
                target,
                RuleWhen.ENTRY,
                RuleMode.SECURITY,
                RuleAction.AUDIT,
                "benchmark",
                HandlerSource.jexlExpr("false"));
        return new CompiledRule(bundle, definition, NO_OP_HANDLER);
    }

    /** Fixture interface used for Tier 3 supertype resolution benchmarks. */
    public interface AuditableGateway {
        /** Authorizes a payment operation. */
        void authorize(String account, int amount);
    }

    /** Fixture abstract base class implementing {@link AuditableGateway}. */
    public abstract static class BasePaymentGateway implements AuditableGateway {
        /** {@inheritDoc} */
        @Override
        public void authorize(String account, int amount) {
            // Benchmark hierarchy placeholder.
        }
    }

    /** Fixture concrete subclass matched via its {@link AuditableGateway} supertype. */
    public static final class ConcreteStripeGateway extends BasePaymentGateway {
    }

    /** Fixture class unrelated to {@link AuditableGateway} for miss benchmarks. */
    public static final class UnmatchedService {
        /** No-op fixture method. */
        public void other(String account, int amount) {
            // Benchmark miss placeholder.
        }
    }
}
