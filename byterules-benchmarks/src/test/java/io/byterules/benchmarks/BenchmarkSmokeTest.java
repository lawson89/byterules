package io.byterules.benchmarks;

import org.junit.jupiter.api.Test;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BenchmarkSmokeTest {

    @Test
    void allBenchmarkSuitesRunInProcess() throws Exception {
        Options options = new OptionsBuilder()
                .include("io\\.byterules\\.benchmarks\\.(InstrumentationDispatchBenchmark|RegistryLookupBenchmark|HandlerAndAuditExecutionBenchmark)\\..*")
                .forks(0)
                .threads(2)
                .warmupIterations(1)
                .warmupTime(TimeValue.milliseconds(25))
                .measurementIterations(1)
                .measurementTime(TimeValue.milliseconds(25))
                .shouldFailOnError(true)
                .build();

        Collection<RunResult> results = new Runner(options).run();
        assertFalse(results.isEmpty(), "Expected JMH smoke run to produce benchmark results");

        Set<String> seenClasses = new HashSet<String>();
        for (RunResult result : results) {
            String benchmark = result.getPrimaryResult().getLabel();
            double score = result.getPrimaryResult().getScore();
            assertFalse(Double.isNaN(score), "Benchmark score must not be NaN for " + benchmark);
            assertTrue(Double.isFinite(score), "Benchmark score must be finite for " + benchmark);
            assertTrue(score >= 0.0, "Benchmark score must be non-negative for " + benchmark);

            String fqcn = result.getParams().getBenchmark();
            int lastDot = fqcn.lastIndexOf('.');
            if (lastDot > 0) {
                seenClasses.add(fqcn.substring(0, lastDot));
            }
        }

        assertTrue(
                seenClasses.contains(InstrumentationDispatchBenchmark.class.getName()),
                "Missing InstrumentationDispatchBenchmark results");
        assertTrue(
                seenClasses.contains(RegistryLookupBenchmark.class.getName()),
                "Missing RegistryLookupBenchmark results");
        assertTrue(
                seenClasses.contains(HandlerAndAuditExecutionBenchmark.class.getName()),
                "Missing HandlerAndAuditExecutionBenchmark results");
    }
}
