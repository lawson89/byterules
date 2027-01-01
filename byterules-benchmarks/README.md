# ByteRules Benchmarks (`byterules-benchmarks`)

Opt-in JMH 1.37 microbenchmark suite targeting Java 8 (`--release 8`) for measuring ByteRules' runtime overhead across instrumentation dispatch, 3-tier registry lookup, rule handler execution, and loopback UDP audit streaming.

This module is excluded from default `mvn verify` builds and activated via the `-Pbenchmarks` Maven profile.

## Benchmark Suites

- **`InstrumentationDispatchBenchmark`**: Measures end-to-end invocation cost across separate target classes (`UninstrumentedTarget`, `EmptyRegistryInstrumentedTarget`, `UnmatchedTargetKeyInstrumentedTarget`, `JavaRuleInstrumentedTarget`, `JexlRuleInstrumentedTarget`) so Byte Buddy transformations never pollute the uninstrumented JIT baseline.
- **`RegistryLookupBenchmark`**: Benchmarks `MatchingRuleRegistry.resolveHandlers(targetKey, targetClass, false)` on 16-rule registries across Tier 1 (bounded `resolvedCache` memoizing exact `directHandlersByKey` lookups), Tier 2 (bounded `ConcurrentHashMap` for `params` overloads with lazy key parsing), and Tier 3 (lock-free `WeakClassCache` per-class cache for `supertype` matchers), both single-threaded and under `@Threads(8)` contention.
- **`HandlerAndAuditExecutionBenchmark`**: Isolates `RuleDispatcher.onEnter(...)` overhead for a Janino `.java` pass-through handler, a Janino `.java` handler emitting an `AuditEvent` (`LongAdder` metrics + no-op sink), an allocation-free `InvocationJexlContext` multi-clause guardrail expression, and non-blocking `UdpAuditSink.audit(AuditEvent)` queue offer with a background loopback (`127.0.0.1`) drain socket.

## Build & Smoke Test

Compile, run the fast in-process JUnit 5 `BenchmarkSmokeTest` (`forks(0)`), and package the standalone executable uber-JAR (`byterules-benchmarks/target/benchmarks.jar`):

```bash
mvn -B -Pbenchmarks -pl byterules-benchmarks -am package
```

To run only the smoke test:

```bash
mvn -B -Pbenchmarks -pl byterules-benchmarks -am test
```

## Running JMH Benchmarks

The shaded `benchmarks.jar` runs without a manual `-Xbootclasspath/a` flag because `byterules-bootstrap` is already shaded onto the app classloader. On startup, `BootstrapBenchmarkSupport` skips appending `/META-INF/byterules-bootstrap.jar` when `RuleDispatcher` is already visible on the app classloader (to avoid `LinkageError`), and only injects it onto the Bootstrap ClassLoader if it is absent from both the bootstrap and app classloaders.

### Full Suite (default settings: 3x1s warmup, 5x1s measurement, 1 fork)

```bash
java -jar byterules-benchmarks/target/benchmarks.jar
```

### Run a Single Suite or Benchmark

```bash
java -jar byterules-benchmarks/target/benchmarks.jar InstrumentationDispatchBenchmark
java -jar byterules-benchmarks/target/benchmarks.jar RegistryLookupBenchmark
java -jar byterules-benchmarks/target/benchmarks.jar HandlerAndAuditExecutionBenchmark
```

### GC Allocation Profiling (`-prof gc`)

```bash
java -jar byterules-benchmarks/target/benchmarks.jar -prof gc
```

### Quick Smoke Verification in a Forked JVM

```bash
java -jar byterules-benchmarks/target/benchmarks.jar -wi 1 -i 2 -r 200ms -w 200ms -f 1
```
