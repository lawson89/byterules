# ByteRules End-to-End Rule Lifecycle

This guide documents the complete lifecycle of a ByteRules rule—from JVM agent startup and bundle discovery through in-memory compilation, phase-aware Byte Buddy instrumentation, atomic hot-reload, and zero-allocation runtime dispatch.

> For a concise overview and quickstart, see [`README.md`](../README.md#rule-lifecycle-how-byterules-works).

## End-to-End Lifecycle Diagram

```mermaid
flowchart TD
    subgraph S1["1. Agent Startup & Bundle Discovery"]
        AgentInit["ByteRulesAgent.premain / agentmain<br/>Parse AgentConfig (bundles, reload, pollMs, auditStderr, auditUdpPort)"]
        BootInject["Bootstrap ClassLoader Injection<br/>Extract /META-INF/byterules-bootstrap.jar<br/>appendToBootstrapClassLoaderSearch"]
        Discover["BundleLoader.loadBundles<br/>Resolve bundle.toml files, single bundle dirs,<br/>or sorted child dirs (&lt;parent&gt;/*/bundle.toml)"]
        AgentInit --> BootInject --> Discover
    end

    subgraph S2["2. Validation, Compilation & 3-Tier Registry"]
        ParseToml["TOML & Path Validation (BundleLoader)<br/>[bundle] & [[rules]], toRealPath() containment,<br/>unique bundle IDs, -Dbyterules.test.enabled gating"]
        Compile["RuleSetCompiler<br/>• Janino (.java) → disposable BundleClassLoader<br/>  wrapped in PhaseAwareRuleHandler<br/>• JEXL 3 (expr / .jexl) → JexlPermissions.RESTRICTED<br/>  + jexl_allow + static variable validation"]
        Registry["MatchingRuleRegistry.fromCompiledRules<br/>Pre-partition PhaseHandlers (all / enter / exit):<br/>• Tier 1: resolvedCache → directHandlersByKey (max 16,384)<br/>• Tier 2: Bounded ConcurrentHashMap (params, lazy parse, max 16,384)<br/>• Tier 3: Lock-free WeakClassCache&lt;Class&lt;?&gt;, ...&gt; (supertype, max 256/class)"]
        ParseToml --> Compile --> Registry
    end

    subgraph S3["3. Phase-Aware Bytecode Attachment & Atomic Hot-Reload"]
        ReloadMgr["DynamicRuleManager.reload<br/>1. Offline compile (keeps old rules on failure)<br/>2. Atomic volatile swap: RuleDispatcher.setRegistry()<br/>3. Diff Map&lt;TargetMatcherSpec, RuleWhen&gt;"]
        ByteBuddy["ByteBuddyInstrumentationEngine<br/>Minimal Advice + @TargetKey LDC constant:<br/>• MethodEntryAdvice (ENTRY)<br/>• VoidMethodExitAdvice / NonVoidMethodExitAdvice (method EXIT)<br/>• ConstructorExitAdvice (&lt;init&gt; EXIT)<br/>Retransform ONLY delta loaded classes (0 if logic-only)"]
        Watcher["Hot-Reload Triggers (reload=watch|manual)<br/>ReloadTriggerWatcher polls &lt;bundleRoot&gt;/.reload<br/>or dynamic agentmain re-attach"]
        ReloadMgr --> ByteBuddy
        Watcher -.->|triggers atomic reload| ReloadMgr
    end

    subgraph S4["4. Runtime Dispatch, Enforcement & Observability"]
        TargetCall["Instrumented Method / Constructor<br/>Passes @TargetKey constant ('Class#method(params)'),<br/>targetClass, signature, self, args, returnValue, thrown"]
        DispatchFast["RuleDispatcher.onEnter / onExit<br/>1. Fast exit if registry.isEmpty() or IN_AGENT<br/>2. snapshot.resolveHandlers(targetKey, targetClass, exit)<br/>3. Short-circuit (0 allocations) if empty"]
        Execute["Handler Execution & Enforcement<br/>Single InvocationContext (+ RuleContext.current())<br/>• RuntimeMetrics.recordEvaluated() (LongAdder)<br/>• BLOCK → recordBlocked() & throw RuleBlockedException<br/>• INJECT → override returnValue on EXIT + recordInjected()<br/>• AUDIT → fail-open (recordRuleError() + ERROR event)"]
        AuditObs["Observability & Auditing<br/>• DispatchingAuditSink → primary AuditSink<br/>  (AsyncStderrAuditSink by default) + listeners (UdpAuditSink → 127.0.0.1:&lt;port&gt; JSON)<br/>• ByteRulesStatus.current() merges AgentStatus + LongAdder counts"]
        TargetCall --> DispatchFast --> Execute --> AuditObs
    end

    Discover --> ParseToml
    Registry --> ReloadMgr
    ByteBuddy --> TargetCall
```

---

## Stage 1 — Agent Initialization & Bundle Discovery

### Entry Points & Re-Attach Routing
- **JVM startup (`-javaagent:...`)**: `ByteRulesAgent.premain(String agentArgs, Instrumentation inst)` (`byterules-agent/src/main/java/io/byterules/agent/ByteRulesAgent.java:24`).
- **Dynamic attach**: `ByteRulesAgent.agentmain(String agentArgs, Instrumentation inst)` (`ByteRulesAgent.java:28`).
- Both delegate to `ByteRulesAgent.initialize(...)` (`ByteRulesAgent.java:53-86`), which parses `AgentConfig.parse(agentArgs)` (`bundles`, `reload=watch|manual|none`, `pollMs`, `auditStderr=async|sync|off`, `auditUdpPort`, `auditAppName`, or fallback `-Dbyterules.bundles`).
- If the agent is already initialized, subsequent `agentmain` calls route through `ByteRulesRuntime.handleReattach(agentArgs, mode)` (`ByteRulesRuntime.java:58`).

### Bootstrap ClassLoader Injection
`ByteRulesAgent.ensureBootstrapJarInjected(Instrumentation inst)` (`ByteRulesAgent.java:88-110`) ensures instrumented JDK classes (such as `java.lang.ProcessBuilder`, `java.net.Socket`, or `java.sql.Statement`) and application classes across any `ClassLoader` share one zero-dependency runtime SPI:

1. Probes `Class.forName("io.byterules.bootstrap.RuleDispatcher", false, null)`. If already visible on the Bootstrap ClassLoader, returns immediately.
2. Calls `RuleFiles.extractEmbeddedBootstrapJar(ByteRulesAgent.class)` (`byterules-agent/src/main/java/io/byterules/agent/config/RuleFiles.java:50-64`) to copy the embedded `/META-INF/byterules-bootstrap.jar` resource (`RuleFiles.EMBEDDED_BOOTSTRAP_JAR_RESOURCE`) to a temporary JAR marked `deleteOnExit()`.
3. Appends the JAR via `Instrumentation.appendToBootstrapClassLoaderSearch(new JarFile(...))`.

Because `byterules-bootstrap` lives on the Bootstrap ClassLoader on Java 9+, it has zero third-party dependencies and only references `java.base` types (no direct `java.sql.*` imports). See [`classloading.md`](classloading.md) for the complete 3-tier classloader topology, Spring Boot / multi-WAR Tomcat behavior, and parent-first vs. child-first delegation details.

### Ordered Bundle Discovery & Containment
`AgentConfig.parse(...)` splits `bundles` on `File.pathSeparator` via `RuleFiles.splitPathTokens(...)` before passing the resulting `List<Path>` to `BundleLoader.loadBundles(List<Path> paths, boolean testModeEnabled)` (`byterules-agent/src/main/java/io/byterules/agent/config/BundleLoader.java:127-189`), which normalizes each path and resolves entries in order:

1. **Direct manifest file** (`/path/to/bundle.toml`) — loads that single bundle manifest.
2. **Single bundle directory** containing `bundle.toml` (`/path/to/my-bundle/`) — loads `<dir>/bundle.toml`.
3. **Parent bundle directory** without a root `bundle.toml` (`/path/to/bundles/`) — scans immediate child directories containing `bundle.toml` in sorted lexicographical order (`discoverChildBundleDirectories`).

During loading, `BundleLoader` enforces:
- **Globally unique `[bundle].id`** values across all loaded bundles.
- **Strict symlink containment (`verifyRealPathContainment`)**: uses `toRealPath()` to guarantee `handler`, `script`, and `icon` paths stay within their owning bundle root directory.

---

## Stage 2 — Validation, Filtering & In-Memory Compilation

### Enablement & `TEST`-Mode Gating
Before compilation (`BundleLoader.java:242-252`, `RuleSetCompiler.java:62-101`):
- Disabled bundles (`enabled = false` in `[bundle]`) and disabled rules (`enabled = false` in `[[rules]]`) are skipped.
- Rules with `mode = "TEST"` (explicit or inherited from `[bundle].default_mode`) are skipped unless `-Dbyterules.test.enabled=true` is set on the JVM.
- Excluded `.java` handler files belonging solely to skipped rules are omitted from Janino source scanning unless referenced by another active rule.

### Handler Compilation
`RuleSetCompiler` (`byterules-agent/src/main/java/io/byterules/agent/compiler/RuleSetCompiler.java`) compiles each active rule according to its `HandlerSourceType`:

- **Janino `.java` handlers (`JavaFileRuleCompiler.compileBundle`)**:
  - Compiles all active `.java` files in a bundle together in memory so handlers can share sibling helper classes within the bundle.
  - Loads the compiled bytecode into a disposable per-bundle, per-reload `BundleClassLoader` (eligible for garbage collection once a reload replaces the registry). See [`classloading.md`](classloading.md) for `BundleClassLoader` isolation, compile-time vs. runtime visibility, and memory-safety patterns for `RuleContext.global()`.
  - Instantiates the handler via its no-arg constructor and wraps it in `PhaseAwareRuleHandler`, binding `RuleMetadata` and restricting `onEnter`/`onExit` calls to the rule's configured `RuleWhen`.
- **Restricted JEXL 3 expressions & scripts (`JexlEngineFactory`, `JexlRuleHandler.compile`)**:
  - Builds a restricted Apache Commons JEXL 3 engine using `JexlPermissions.RESTRICTED` plus `io.byterules.bootstrap.*`, `io.byterules.bootstrap.helpers.*`, and any bundle-scoped `jexl_allow` patterns.
  - Configures strict, non-safe evaluation (`strict(true)`, `safe(false)`, null-safe `JexlArithmetic(false)`) so misspelled methods/properties and denied calls fail loudly at runtime instead of silently returning `null`.
  - Runs compile-time top-level variable validation (`JexlRuleHandler.validateVariables`) against `InvocationJexlContext` built-ins and allowed static prefixes.

### Phase-Partitioned 3-Tier `MatchingRuleRegistry`
`MatchingRuleRegistry.fromCompiledRules(List<CompiledRule>)` (`byterules-agent/src/main/java/io/byterules/agent/compiler/MatchingRuleRegistry.java:48-85`) pre-partitions matched rules into immutable `PhaseHandlers` containers holding `all`, `enter`, and `exit` lists (sharing list references whenever a phase set is identical):

| Tier | Backing Structure | Key / Limit | When Used |
| --- | --- | --- | --- |
| **Tier 1** | Bounded `ConcurrentHashMap<String, PhaseHandlers>` (`resolvedCache`) over immutable `directHandlersByKey` | Full `targetKey` memoization (both hits & `EMPTY` misses, `MAX_CACHE_SIZE = 16384`) | No `params` or `supertype` matchers exist in the ruleset |
| **Tier 2** | Bounded `ConcurrentHashMap<String, PhaseHandlers>` (`resolvedCache`) | Raw `targetKey` checked first; `indexOf('#')` / `substring` parsing only on miss (`MAX_CACHE_SIZE = 16384`) | `params` overload matchers exist without `supertype` |
| **Tier 3** | Lock-free `WeakClassCache<ConcurrentHashMap<String, PhaseHandlers>>` (immutable `volatile WeakEntry[]` + `ReferenceQueue`) | Weak `Class<?>` identity key (`MAX_TRACKED_CLASSES = 4096`), per-class `MAX_PER_CLASS_CACHE_SIZE = 256` | One or more `supertype` matchers exist |

**Why `WeakClassCache` instead of `java.lang.ClassValue`?** `ClassValue` attaches computed values strongly to the target `Class<?>`, which would pin `RuleHandler` instances and leak retired `BundleClassLoader`s across hot-reloads (`MatchingRuleRegistry.java:30-33`). The volatile open-addressed `WeakEntry[]` table keeps steady-state reads wait-free and zero-allocation (`0 B/op`) while allowing both retired registries and unloaded target `ClassLoader`s to be garbage-collected cleanly.

---

## Stage 3 — Phase-Aware Bytecode Attachment & Atomic Hot-Reload

### Minimal Phase-Aware Advice Selection
`ByteBuddyInstrumentationEngine` (`byterules-agent/src/main/java/io/byterules/agent/runtime/ByteBuddyInstrumentationEngine.java:90-275`) aggregates `Map<TargetMatcherSpec, RuleWhen>` across all compiled rules and installs a `ResettableClassFileTransformer` configured with:
- `disableClassFormatChanges()`
- `assureReadEdgeTo(instrumentation, RuleDispatcher.class)` (Java 9+ JPMS readability)
- `AgentBuilder.RedefinitionStrategy.RETRANSFORMATION`
- `createIgnoreMatcher()` to exclude ByteRules, Byte Buddy, JDK internals, and proxy types

For each matched non-abstract, non-native method or constructor, it attaches **only** the advice classes needed for its combined `RuleWhen`:
- **`MethodEntryAdvice`** (`@Advice.OnMethodEnter`) — when `ENTRY` or `BOTH`.
- **`VoidMethodExitAdvice`** (`@Advice.OnMethodExit(onThrowable = Throwable.class)`) — for `void` methods when `EXIT` or `BOTH`.
- **`NonVoidMethodExitAdvice`** (with dynamic, writable `@Advice.Return`) — for non-`void` methods when `EXIT` or `BOTH`, enabling return-value overrides when `thrown == null`.
- **`ConstructorExitAdvice`** — for constructors (`<init>`) when `EXIT` or `BOTH` (`onThrowable` is omitted to satisfy JVM bytecode verifier rules on uninitialized `this`).

### Compile-Time `@TargetKey` Constant Folding
`TargetKeyOffsetMapping.resolve(...)` (`byterules-agent/src/main/java/io/byterules/agent/runtime/TargetKeyOffsetMapping.java:51-63`) computes the canonical key at instrumentation time and emits it as a constant pool `LDC` string via `Target.ForStackManipulation.of(targetKey)`:

```text
<declaringClass>#<internalMethodName>(<erasedParamType1>,<erasedParamType2>)
```

This eliminates per-invocation `Method` reflection and string concatenation on hot paths.

### Atomic Hot-Reload & Delta Retransformation
Hot-reloads are triggered by:
- **`ReloadTriggerWatcher`** polling `<bundleRoot>/.reload` every `pollMs` when `reload=watch`.
- **Dynamic `agentmain` re-attach** when `reload=watch` or `reload=manual`.

Inside `DynamicRuleManager.reload()` (`byterules-agent/src/main/java/io/byterules/agent/runtime/DynamicRuleManager.java:72-138`):
1. **Offline compilation first:** Bundles are parsed and compiled completely before mutating runtime state. If compilation fails, the active `CompiledRuleSet` stays untouched and the error is recorded in `ByteRulesStatus`.
2. **Atomic `volatile` swap:** On success, `RuleDispatcher.setRegistry(newRegistry)` atomically swaps the active `RuleRegistry`.
3. **Zero-cost logic-only reloads:** If `Map<TargetMatcherSpec, RuleWhen>` has not changed, **zero classes are retransformed**.
4. **Delta-only retransformation with rollback:** When target phases change, `collectDeltaClasses(...)` selects only loaded modifiable classes whose matched method/phase sets changed and calls `Instrumentation.retransformClasses(...)`, rolling back the transformer on failure.

---

## Stage 4 — Runtime Dispatch, Failure Isolation & Observability

### Zero-Allocation Fast Paths
`RuleDispatcher.dispatch(...)` (`byterules-bootstrap/src/main/java/io/byterules/bootstrap/RuleDispatcher.java:318-352`) avoids allocating `InvocationContext` whenever no rule applies:

1. Reads `volatile RuleRegistry snapshot = registry`. Immediately returns if `snapshot.isEmpty()` (before touching `ThreadLocal`).
2. Reads the reusable per-thread guard `boolean[] guard = IN_AGENT.get()` (anonymous `ThreadLocal<boolean[]>` returning `new boolean[1]`, avoiding early bootstrap `LambdaMetafactory` recursion and per-call `ThreadLocalMap$Entry` churn). If `guard[0]` is already `true`, returns immediately so nested agent calls (logging, sockets, JDBC) cannot recurse.
3. Sets `guard[0] = true` (reset to `false` in `finally`), calls `snapshot.resolveHandlers(targetKey, targetClass, exit)`, and returns immediately with **zero allocations** if the returned list is `null` or empty.

### Context Binding & Execution
When one or more handlers match the active phase:
- A single `InvocationContext` is allocated per phase invocation, capturing `signature`, `targetClass`, `self`, `args`, `returnValue`, `thrown`, `DispatchingAuditSink.INSTANCE`, and linking `RuleContext.current()` (principal `user` and scoped/global attributes).
- For each handler, `RuleDispatcher.dispatchHandler(...)` (`RuleDispatcher.java:293-316`):
  - Calls `RuntimeMetrics.recordEvaluated()` (`LongAdder`).
  - Binds `handler.metadata()` via `ctx.setCurrentRule(meta)` (restored in `finally`).
  - Invokes `handler.onEnter(ctx)` or `handler.onExit(ctx)` (for JEXL rules, `JexlRuleHandler` evaluates against a lightweight `InvocationJexlContext` wrapper (no `HashMap` copy)).

### Enforcement & Failure Isolation
- **`BLOCK`**: `ctx.enforce(...)` (or a truthy return from a `BLOCK` JEXL rule) emits a `BLOCK` `AuditEvent` and throws `RuleBlockedException` (`SecurityException`). `RuleDispatcher` increments `RuntimeMetrics.recordBlocked()` once and propagates the exception to abort the target call.
- **`INJECT`**: `ctx.setReturnValue(val)` (or a non-`null` return from an `EXIT` `INJECT` JEXL rule) overrides the method's return value on normal exit (`thrown == null`). `RuntimeMetrics.recordInjected()` is incremented by `DispatchingAuditSink.audit(AuditEvent)` when an `INJECT` audit event is emitted (automatic in `JexlRuleHandler`, explicit via `ctx.audit(...)` in Java handlers).
- **`AUDIT` (fail-open) vs. `BLOCK`/`INJECT` (fail-closed)**:
  - If an `AUDIT` handler throws a non-`Error` `Throwable`, `RuleDispatcher` catches it, increments `RuntimeMetrics.recordRuleError()`, emits an `ERROR` `AuditEvent`, and lets the application method continue normally.
  - Exceptions thrown by `BLOCK` or `INJECT` handlers propagate immediately (fail-closed).
  - JVM `Error` instances always propagate.

### Auditing & Live Telemetry
- **`DispatchingAuditSink`**: dispatches each `AuditEvent` to the primary `AuditSink` (by default `AsyncStderrAuditSink` installed by the agent when `RuleDispatcher.isDefaultAuditSink()` is `true`, or `System.err::println` in `auditStderr=sync` / standalone bootstrap mode, or a quiet no-op sink in `auditStderr=off`, or a custom host `RuleDispatcher.setAuditSink(...)`) and all registered listener sinks.
- **`AsyncStderrAuditSink`** (`byterules-agent/src/main/java/io/byterules/agent/audit/AsyncStderrAuditSink.java`): enqueues raw `AuditEvent` and `String` entries non-blockingly onto a bounded `ArrayBlockingQueue` (`DEFAULT_QUEUE_CAPACITY = 4096`) and batch-drains up to `64` items per flush on the single daemon thread `byterules-audit-stderr-writer` inside `RuleDispatcher.runAsAgent(...)`, emitting throttled drop-summary warnings (`5s` interval and final shutdown drain).
- **`UdpAuditSink`** (`byterules-agent/src/main/java/io/byterules/agent/audit/UdpAuditSink.java:28-60`): enqueues events non-blockingly onto a bounded `ArrayBlockingQueue` (`DEFAULT_QUEUE_CAPACITY = 1024`) and drains them on a single daemon thread as compact UTF-8 JSON datagrams (`DEFAULT_MAX_DATAGRAM_BYTES = 8192`, `AuditEventJsonSerializer.DEFAULT_MAX_BYTES`) strictly to loopback **`127.0.0.1:<auditUdpPort>`** (for ByteRules Studio).
- **`ByteRulesStatus.current()`**: merges the latest `AgentStatus` reload snapshot with live `LongAdder` counters (`evaluatedCount`, `auditCount`, `blockedCount`, `injectedCount`, `ruleErrorCount`).

---

## Quick Reference: Stage-to-Class Mapping

| Stage | Module | Key Classes |
| --- | --- | --- |
| **1. Startup & Discovery** | `byterules-agent` | `ByteRulesAgent`, `AgentConfig`, `AuditStderrMode`, `ByteRulesRuntime`, `RuleFiles`, `BundleLoader` |
| **2. Validation & Compilation** | `byterules-agent` | `RuleSetCompiler`, `JavaFileRuleCompiler`, `JexlEngineFactory`, `JexlRuleHandler`, `InvocationJexlContext`, `PhaseAwareRuleHandler`, `MatchingRuleRegistry` |
| **3. Instrumentation & Hot-Reload** | `byterules-agent` | `DynamicRuleManager`, `ReloadTriggerWatcher`, `ByteBuddyInstrumentationEngine`, `TargetKeyOffsetMapping`, `MethodEntryAdvice`, `VoidMethodExitAdvice`, `NonVoidMethodExitAdvice`, `ConstructorExitAdvice` |
| **4. Dispatch & Observability** | `byterules-bootstrap` / `byterules-agent` | `RuleDispatcher`, `InvocationContext`, `RuleContext`, `RuntimeMetrics`, `ByteRulesStatus`, `DispatchingAuditSink`, `AsyncStderrAuditSink`, `UdpAuditSink`, `AuditEventJsonSerializer` |
