# ByteRules

Modern JVM Runtime Injection & Security Agent (Java 8+).

ByteRules lets you enforce runtime security guardrails, audit sensitive calls, inject return values, and run `TEST`-mode test rules (exception/fault injection and return-value stubbing during tests) using self-contained **Rule Bundles** (`bundle.toml` + Janino `.java` handlers + sandboxed JEXL 3 expressions/scripts) with phase-aware Byte Buddy instrumentation, structured auditing, and hot-reload support.

## Quickstart

### Download Pre-Built Release JARs

Download the following assets from the **GitHub Releases** page (no Maven required):

- `byterules-agent-0.1.0.jar` — shaded `-javaagent` JAR (embeds `byterules-bootstrap`)
- `byterules-demo-0.1.0.jar` — interactive vulnerable demo web app
- `byterules-studio-0.1.0.jar` — desktop companion (Swing + FlatLaf)
- `byterules-bundles-0.1.0.zip` — starter demo bundles, `spring-boot-4-jdbc-audit`, and JSON Schema
- `SHA256SUMS.txt` — SHA-256 checksums for all release assets

Verify checksums, unpack the bundles, and launch the protected demo paired with ByteRules Studio:

```bash
sha256sum -c SHA256SUMS.txt
unzip byterules-bundles-0.1.0.zip

# Start the demo app protected by ByteRules (streaming audit events to Studio on 127.0.0.1:41234)
java -javaagent:byterules-agent-0.1.0.jar=bundles=demo-bundles,auditUdpPort=41234 \
  -jar byterules-demo-0.1.0.jar \
  --bundles=demo-bundles

# In a second terminal, launch ByteRules Studio
java -jar byterules-studio-0.1.0.jar --bundles demo-bundles --port 41234
```

### Build & Verify from Source

```bash
# Build bootstrap + shaded agent JAR, run unit tests, and run forked-JVM -javaagent integration tests
mvn verify
```

The shaded, self-contained agent JAR is produced at:

```text
byterules-agent/target/byterules-agent-0.1.0.jar
```

### Try the Interactive Demo

Build and run the vulnerable demo web app with starter security, policy, and test-rule bundles:

```bash
mvn -Pdemo package
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=examples/byterules-demo/bundles \
  -jar examples/byterules-demo/target/byterules-demo-0.1.0.jar \
  --bundles=examples/byterules-demo/bundles
```

See [`examples/byterules-demo/README.md`](examples/byterules-demo/README.md) for full walkthroughs (unprotected baseline, protected mode, and `TEST`-mode fault injection).


## Performance & Runtime Overhead

- **Zero instrumentation on non-matched classes:** Only types matching active `class`, `classes`, or `supertype` specs are transformed; unmatched JDK and application classes incur zero bytecode overhead.
- **Phase-aware minimal Byte Buddy advice:** Entry-only rules attach entry-only advice, and exit-only rules attach exit-only advice—avoiding unnecessary `@Advice.Enter`/`@Advice.Exit` boxing or return-value capture when not needed.
- **Tiered target resolution caching:** Target resolution matches strictly against the instrumented declaring `targetClass` — memoizing direct exact-class rules in a bounded `resolvedCache` over an immutable `String` map, caching exact `params`-descriptor rules with lazy key parsing in `resolvedCache`, and using a GC-safe lock-free per-instance `WeakClassCache` only when `supertype` matchers are active.
- **Allocation-free JEXL & bounded helper caches:** JEXL invocation contexts expose `self`, `args`, `ret`, `thrown`, `user`, `rule`, and helper bindings directly without per-call `HashMap` allocation; regex pattern caches are bounded, and IPv4/IPv6 CIDR checks run without DNS lookups.
- **Delta class retransformation on hot reload:** Reloading a bundle swaps the active rule registry atomically and only retransforms classes whose target matchers or phases actually changed.

### Representative JMH Microbenchmark Measurements

Reproducible JMH 1.37 benchmarks live in the opt-in [`byterules-benchmarks/`](byterules-benchmarks/README.md) module (`-Pbenchmarks`):

```bash
mvn -B -Pbenchmarks -pl byterules-benchmarks -am package
java -jar byterules-benchmarks/target/benchmarks.jar
java -jar byterules-benchmarks/target/benchmarks.jar -prof gc
```

Quick forked-JVM verification pass (`-wi 1 -i 2 -r 250ms -w 250ms -f 1 -prof gc`, OpenJDK 25.0.4+7-LTS, Linux x86_64):

| Benchmark | Latency (`ns/op`) | Alloc (`B/op`) |
| :--- | ---: | ---: |
| `InstrumentationDispatchBenchmark.baselineUninstrumented` | 0.55 | ~0 |
| `InstrumentationDispatchBenchmark.instrumentedEmptyRegistry` | 0.97 | ~0 |
| `InstrumentationDispatchBenchmark.instrumentedUnmatchedTargetKey` | 10.92 | ~0 |
| `InstrumentationDispatchBenchmark.instrumentedMatchedJavaHandler` | 32.46 | 32 |
| `InstrumentationDispatchBenchmark.instrumentedMatchedJexlHandler` | 267.48 | 416 |
| `RegistryLookupBenchmark.tier1ExactClassHit` (1T / 8T) | 3.68 / 8.15 | ~0 |
| `RegistryLookupBenchmark.tier2ParamsDescriptorHit` (1T / 8T) | 3.67 / 9.02 | ~0 |
| `RegistryLookupBenchmark.tier3SupertypeHit` (1T / 8T) | 8.23 / 19.73 | ~0 |
| `HandlerAndAuditExecutionBenchmark.janinoJavaPassThrough` | 19.53 | ~0 |
| `HandlerAndAuditExecutionBenchmark.janinoJavaAuditEmit` | 80.51 | 64 |
| `HandlerAndAuditExecutionBenchmark.jexlExpressionPassThrough` | 251.12 | 360 |
| `HandlerAndAuditExecutionBenchmark.udpAuditSinkEnqueueAndLoopbackSend` | 30.75 | 4.9 |

*Numbers vary by CPU, JVM version, and warmup duration; treat these as quick-pass reference points and run the full default JMH configuration (`java -jar byterules-benchmarks/target/benchmarks.jar`) for regression comparisons.*

## Architecture & Project Structure

ByteRules is organized as a two-module Maven build targeting Java 8 (`--release 8`), plus opt-in `byterules-studio` (desktop companion), `byterules-benchmarks` (JMH microbenchmarks), and `examples/byterules-demo` modules, and a JSON Schema for editor support:

```text
byterules/
├── byterules-bootstrap/                  # Zero-dependency runtime SPI injected onto the Bootstrap ClassLoader
│   └── io.byterules.bootstrap            # Dispatcher, handler SPI, invocation/rule contexts, audit & status APIs
├── byterules-agent/                      # Shaded -javaagent / AgentMain implementation
│   ├── io.byterules.bootstrap.helpers    # Unshaded shared helpers for Java & JEXL rules (HTTP, JDBC, Net, PII, Process, Reflect, Text)
│   └── io.byterules.agent                # Agent entry points, runtime coordinator, and reload policy
│       ├── audit/                        # Loopback-only (127.0.0.1) UDP audit sink & JSON serializer
│       ├── config/                       # TOML bundle loader, manifest validation, and rule/target models
│       ├── compiler/                     # Janino .java compiler, restricted JEXL 3 engine, and rule registry
│       ├── runtime/                      # Phase-aware Byte Buddy engine, advice classes, and atomic reload manager
│       └── watch/                        # .reload trigger file watcher
├── byterules-studio/                     # Opt-in (-Pstudio) Swing + FlatLaf desktop companion
├── byterules-benchmarks/                 # Opt-in (-Pbenchmarks) JMH microbenchmark suite
├── examples/byterules-demo/              # Opt-in (-Pdemo) vulnerable web app & starter bundles
├── bundles/spring-boot-4-jdbc-audit/     # Reference Spring Boot 4 / JDBC audit bundle
└── schemas/bundle.schema.json            # JSON Schema (Draft-07) for bundle.toml IDE autocomplete
```

- **`byterules-bootstrap`**: Zero-dependency runtime SPI automatically appended to the Bootstrap ClassLoader so instrumented JDK and application classes can invoke rule dispatch, context, and status APIs without classloader leaks.
- **`byterules-agent`**: Shaded agent JAR (Byte Buddy, Janino, Apache Commons JEXL 3, TomlJ) providing phase-aware instrumentation (entry-only, exit-only, or entry+exit advice per matched method), tiered cached target resolution, and atomic bundle reloads.
- **`byterules-studio`**: Opt-in (`-Pstudio`) Swing + FlatLaf desktop companion featuring the Bundle Explorer, Rule Authoring Workbench, Scaffolding Wizards (`New Bundle` / `New Rule`), In-Process Dry-Run Tester, and Live Loopback UDP Audit Viewer.
- **`byterules-benchmarks`**: Opt-in (`-Pbenchmarks`) JMH 1.37 microbenchmark suite measuring instrumentation dispatch, 3-tier `MatchingRuleRegistry` lookup/contention, Janino/JEXL handler execution, and loopback UDP audit overhead, with an in-process JUnit 5 smoke test.
- **`examples/byterules-demo`**: Interactive demo application with starter `jvm-security`, `app-policies`, and `test-rules` bundles.

### ByteRules Studio (Optional Desktop Companion)

Build and launch the standalone desktop companion with:

```bash
mvn -Pstudio package
java -jar byterules-studio/target/byterules-studio-0.1.0.jar --bundles examples/byterules-demo/bundles --port 41234
```

See [byterules-studio/README.md](byterules-studio/README.md) for full details on pairing Studio with `-javaagent:byterules-agent.jar=bundles=...,auditUdpPort=41234`.

## Rule Lifecycle (How ByteRules Works)

```text
+-----------------------------------------------------------------------------+
|  1. Startup & Discovery                                                     |
|  ByteRulesAgent.premain / agentmain -> AgentConfig -> Bootstrap Injection   |
|  -> BundleLoader.loadBundles (bundle.toml / dir / sorted child dirs)        |
+-----------------------------------------------------------------------------+
                                      |
                                      v
+-----------------------------------------------------------------------------+
|  2. Validation, Compilation & 3-Tier Registry                               |
|  TEST-mode gating -> Janino (.java -> disposable BundleClassLoader)         |
|  & JEXL 3 (RESTRICTED + jexl_allow + static var check)                      |
|  -> MatchingRuleRegistry (phase-partitioned: exact / params / WeakClassCache)|
+-----------------------------------------------------------------------------+
                                      |
                                      v
+-----------------------------------------------------------------------------+
|  3. Phase-Aware Byte Buddy & Atomic Hot-Reload                              |
|  DynamicRuleManager.reload -> volatile setRegistry() swap                   |
|  -> minimal entry/exit Advice + @TargetKey LDC constant folding             |
|  -> delta-only class retransformation (0 classes on logic-only reload)      |
+-----------------------------------------------------------------------------+
                                      |
                                      v
+-----------------------------------------------------------------------------+
|  4. Zero-Alloc Fast-Path Runtime Dispatch & Observability                   |
|  RuleDispatcher: empty/re-entrancy & phase check -> InvocationContext       |
|  -> AUDIT (fail-open) / BLOCK (RuleBlockedException) / INJECT (return)      |
|  -> DispatchingAuditSink (stderr + 127.0.0.1 UDP JSON) & LongAdder metrics  |
+-----------------------------------------------------------------------------+
```

- **1. Startup & Discovery:** `ByteRulesAgent` parses `AgentConfig`, injects the embedded `/META-INF/byterules-bootstrap.jar` into the Bootstrap ClassLoader so JDK and application classes share one zero-dependency runtime SPI, and resolves bundles via `BundleLoader` with unique IDs and `toRealPath()` symlink containment.
- **2. Compilation & 3-Tier Registry:** Disabled bundles/rules and non-enabled `TEST`-mode rules are filtered before compiling active `.java` handlers with Janino (into a disposable `BundleClassLoader`) and JEXL rules under `JexlPermissions.RESTRICTED`, then indexed into a phase-partitioned 3-tier `MatchingRuleRegistry` (`exact` → `params` → GC-safe lock-free `WeakClassCache` for `supertype`).
- **3. Phase-Aware Attachment & Hot-Reload:** `ByteBuddyInstrumentationEngine` attaches only the entry or exit advice required per matched method with compile-time `@TargetKey` constant folding; `DynamicRuleManager.reload()` swaps the `volatile` registry atomically and retransforms only delta classes (zero retransformations for logic-only edits).
- **4. Runtime Dispatch & Observability:** `RuleDispatcher` short-circuits before allocating `InvocationContext` when the registry is empty, re-entrant, or has no handlers for the active phase; enforces `AUDIT` fail-open vs. `BLOCK`/`INJECT` fail-closed semantics; and reports telemetry via `LongAdder` counters in `ByteRulesStatus` plus `DispatchingAuditSink` (including strictly loopback `127.0.0.1` `UdpAuditSink`).

For the full **Mermaid architectural flowchart**, exact class/method references, constants, and failure-isolation semantics, see [`docs/rule-lifecycle.md`](docs/rule-lifecycle.md).

## Rule Bundles (`bundle.toml`)

Every deployable set of rules is a self-contained **Rules Bundle** directory with a `bundle.toml` manifest, optional `.svg`/`.png` icon, and optional `handlers/` and `scripts/` subdirectories:

```text
my-security-bundle/
├── bundle.toml
├── icon.svg
├── handlers/
│   └── SqlGuard.java
└── scripts/
    └── check.jexl
```

Example `bundle.toml`:

```toml
#:schema ./schemas/bundle.schema.json

[bundle]
id = "io.byterules.security.owasp"
name = "OWASP Guardrails"
version = "1.0.0"
description = "Core runtime security checks"
category = "security"
tags = ["owasp", "runtime"]
author = "ByteRules Team"
date = 2026-12-18
license = "Apache-2.0"
icon = "icon.svg"
enabled = true
default_mode = "SECURITY"
default_action = "AUDIT"
jexl_allow = ["com.example.domain.*"]

[[rules]]
id = "block-high-value-transfer"
class = "com.example.PaymentService"
method = "transfer"
params = ["double", "java.lang.String"]
when = "ENTRY"
action = "BLOCK"
message = "High value transfer blocked"
expr = "args[0] != null && args[0] > 500"
```

### Target Matching & Hook Phases

Each `[[rules]]` entry specifies what to instrument and when:

- **Class Targeting** (specify **exactly one** of `class`, `classes`, or `supertype` — mutually exclusive):
  - `class = "com.example.Foo"` — Single exact fully-qualified class name.
  - `classes = ["com.example.Foo", ...]` — Exact fully-qualified class names.
  - `supertype = "javax.naming.Context"` — Matches any class or interface assignable to the given declaring supertype.
- **Method & Constructor Targeting** (specify either `method` or `methods`):
  - `method = "transfer"` — Exact method name, or `"<init>"` to instrument constructors.
  - `methods = ["execute", "executeQuery", "executeUpdate"]` — Non-empty list of method names (and/or `"<init>"`) sharing the same rule handler.
  - `params = [...]` *(optional)* — Exact erased parameter type list for overload disambiguation (e.g., `[]` for a no-arg method, `["java.lang.String", "int"]`; `"*"` wildcards are not supported). Omit `params` to match all overloads.
- **Hook Phases (`when`):** `ENTRY` (before method/constructor body), `EXIT` (after method/constructor returns or throws), or `BOTH`. Byte Buddy installs only the minimal advice needed for the matched phase(s).
- **Handler Source** (exactly one required per rule):
  - `expr = "..."` — Inline JEXL 3 expression.
  - `script = "scripts/my-rule.jexl"` — External JEXL 3 script file relative to the bundle directory.
  - `handler = "handlers/MyHandler.java"` — External Java 8 `RuleHandler` source file compiled at load time with Janino.

### Actions, `TEST` Mode Gating & Failure Isolation

- **Actions:** `AUDIT` (default), `BLOCK`, `INJECT`. Rules inherit `[bundle].default_action` (or `AUDIT` if omitted) and `[bundle].default_mode` (or `SECURITY` if omitted).
- **`RuleBlockedException`:** `BLOCK` rules throw `RuleBlockedException` (a subclass of `SecurityException`) carrying `getBundleId()`, `getRuleId()`, and `getQualifiedRuleId()` (`<bundle.id>:<rule.id>`).
- **`TEST` Mode Gating:** Rules with `mode = "TEST"` are ignored by default and only loaded when `-Dbyterules.test.enabled=true` is set.
- **Failure Isolation:**
  - `AUDIT` rules **fail open**: if an `AUDIT` handler throws an unexpected exception (anything other than `Error` or `RuleBlockedException`), `RuleDispatcher` emits a structured `ERROR` `AuditEvent` and allows the target call to continue.
  - `BLOCK` and `INJECT` rules **fail closed**: exceptions propagate to the caller so security or fault-injection guarantees are never silently bypassed.

## Writing JEXL Rules

JEXL rules run inside a **sandboxed** Apache Commons JEXL 3 engine (`JexlEngineFactory`) configured with `JexlPermissions.RESTRICTED` plus `io.byterules.bootstrap.*` and `io.byterules.bootstrap.helpers.*`. To allow JEXL rules to call methods on application DTOs, configure `jexl_allow = ["com.example.domain.*"]` in `[bundle]` (scoped strictly to that bundle; bare `"*"` is rejected). Expressions and scripts execute against an allocation-free `InvocationJexlContext` exposing the following variables:

| Variable | Type | Description |
| :--- | :--- | :--- |
| `ctx` | `InvocationContext` | Full invocation context with fluent property access (`ctx.signature`, `ctx.targetClass`, `ctx.self`, `ctx.args`, `ctx.argCount`, `ctx.returnValue`, `ctx.returnValueOverridden`, `ctx.returnValueOverrideCount`, `ctx.thrown`, `ctx.ruleContext`, `ctx.rule`, `ctx.currentUser`) and methods (`ctx.argOrNull(i)`, `ctx.argString(i)`, `ctx.argMap(i)`, `ctx.argList(i)`, `ctx.returnString()`, `ctx.returnMap()`, `ctx.returnList()`, `ctx.argDouble(i, def)`, `ctx.audit(...)`, `ctx.enforce(...)`, `ctx.setReturnValue(...)`) |
| `self` | `Object` | Target instance (`this`), or `null` for static methods |
| `args` | `Object[]` | Method or constructor arguments array |
| `arg0`..`arg3` | `Object` | Null-safe, bounds-safe positional arguments (`null` if out of bounds) |
| `argCount` | `int` | Number of arguments passed to the intercepted call |
| `signature` | `String` | Instrumented method/constructor signature |
| `returnValue` | `Object` | Return value on `EXIT` (or `null` on `ENTRY` / `void` methods) |
| `thrown` | `Throwable` | Exception thrown by the target method on `EXIT`, or `null` |
| `user` | `String` | Current principal from `RuleContext.current().getUser()`, or `"anonymous"` |
| `ruleContext` | `RuleContext` | Active request-scoped `RuleContext` (`ruleContext.get('role')`) |
| `globalContext` | `RuleContext.GlobalContext` | JVM-wide `RuleContext.global()` (`globalContext.get('flag')`) |
| `rule` | `RuleMetadata` | Active rule's metadata (`rule.qualifiedId`, `rule.bundleId`, `rule.ruleId`, `rule.action`) |

### Built-In Shared Helpers (JEXL & Java)

The zero-dependency `io.byterules.bootstrap.helpers` package is exposed both as JEXL context singletons and as `public static` Java methods:

| JEXL Variable | Java Class | Key Null-Tolerant Methods |
| :--- | :--- | :--- |
| `text` | `TextHelpers` | `isBlank(v)`, `containsIgnoreCase(v, s)`, `containsAnyIgnoreCase(v, ...)`, `startsWithAnyIgnoreCase(v, ...)`, `endsWithAnyIgnoreCase(v, ...)`, `matches(v, regex)` (bounded regex cache) |
| `sql` | `JdbcHelpers` | `extractSql(self, args)`, `isWriteQuery(sql)`, `hasInjectionPattern(sql)`, `isPrepared(self)`, `schema(conn)`, `catalog(conn)` |
| `http` | `HttpHelpers` | `method(req)`, `uri(req)`, `header(req, name)`, `queryParam(req, name)`, `clientIp(req)` (works with `javax`/`jakarta` `HttpServletRequest` and `HttpExchange` without servlet deps) |
| `net` | `NetHelpers` | `host(target)`, `port(target)`, `isLoopbackOrPrivate(host)`, `isCloudMetadataIp(host)`, `isScheme(target, ...)` (DNS-free) |
| `proc` | `ProcessHelpers` | `command(self, args)`, `executableName(raw)`, `isShell(raw)` |
| `pii` | `PiiHelpers` | `maskEmail(v)`, `maskSsn(v)`, `maskCreditCard(v)`, `redactMap(map, keys...)` (safe on unmodifiable maps) |

### JEXL Return-Value Semantics

- **`AUDIT` / `BLOCK`:**
  - Returning a non-blank `String` triggers the rule using that string as the dynamic audit / `RuleBlockedException` message.
  - Returning any other truthy value (`true`, non-zero number, non-empty collection) triggers the rule using the rule's configured `message`.
  - Returning `null`, `false`, or a blank `String` takes no action.
- **`INJECT`:** On `EXIT`, returning a non-`null` value automatically overrides the target method's return value (unless the script explicitly called `ctx.setReturnValue(...)`). On `ENTRY` (or when returning `null`), the return value is ignored unless `ctx.setReturnValue(...)` is called explicitly.

### JEXL Examples

#### 1. Inline `expr` `BLOCK` with `RuleContext` and `params` Overload Matching

```toml
[[rules]]
id = "block-unprivileged-high-transfer"
class = "com.example.PaymentService"
method = "transfer"
params = ["double", "java.lang.String"]
when = "ENTRY"
action = "BLOCK"
message = "Transfers over 500 require ADMIN role"
expr = "ctx.argDouble(0, 0.0) > 500 && ruleContext.get('role') != 'ADMIN'"
```

#### 2. Inline `expr` `BLOCK` Using `supertype` (Remote JNDI Guard)

```toml
[[rules]]
id = "block-remote-jndi"
supertype = "javax.naming.Context"
method = "lookup"
when = "ENTRY"
action = "BLOCK"
message = "Blocked remote JNDI lookup (ldap/ldaps/rmi)"
expr = "text.startsWithAnyIgnoreCase(arg0, 'ldap://', 'ldaps://', 'rmi://')"
```

#### 3. External `.jexl` Script `AUDIT` Returning a Custom Diagnostic `String`

In `bundle.toml`:

```toml
[[rules]]
id = "audit-suspicious-sql"
supertype = "java.sql.Statement"
methods = ["execute", "executeQuery", "executeUpdate"]
when = "ENTRY"
action = "AUDIT"
message = "Suspicious SQL query detected"
script = "scripts/audit-suspicious-sql.jexl"
```

In `scripts/audit-suspicious-sql.jexl`:

```javascript
if (sql.hasInjectionPattern(arg0)) {
    return "Suspicious SQL query by user '" + user + "': " + arg0;
}
```

#### 4. External `.jexl` Script `INJECT` Overriding a Return Value on `EXIT`

In `bundle.toml`:

```toml
[[rules]]
id = "force-maintenance-flag"
class = "com.example.FeatureFlags"
method = "isCheckoutEnabled"
params = []
when = "EXIT"
action = "INJECT"
mode = "TEST"
script = "scripts/disable-checkout.jexl"
```

In `scripts/disable-checkout.jexl`:

```javascript
ctx.audit("Overriding checkout feature flag to false for user '" + user + "'");
ctx.setReturnValue(false);
```

## Writing Java Rules (Janino)

For complex logic, collection manipulation, or full Java library access, extend `io.byterules.bootstrap.AbstractRuleHandler` (or implement `RuleHandler`) in a `.java` file under `handlers/`.

- **Java 8 Compatibility:** Handlers are compiled in-memory at load time by Janino—write standard Java 8 syntax (avoid Java 10+ `var`, switch expressions, or records inside handler files).
- **Multi-File Bundle Compilation:** All `.java` files within a bundle (e.g., `handlers/` and sibling helper classes) are compiled together into a single disposable `ClassLoader` per bundle reload, so handlers can import and share bundle-local helper classes while remaining hot-reload GC-able. See [`docs/classloading.md`](docs/classloading.md) for how `BundleClassLoader` isolation interacts with Spring Boot executable fat JARs (`LaunchedClassLoader`), multi-WAR Tomcat, parent-first vs. child-first classloaders, and hot-reload GC safety.
- **`AbstractRuleHandler` Helpers:** Extend `AbstractRuleHandler` for concise `argOrNull(ctx, i)`, `argString(ctx, i)`, `argMap(ctx, i)`, `argList(ctx, i)`, `argAs(ctx, i, type)`, `argLong(ctx, i, def)`, `argDouble(ctx, i, def)`, `returnString(ctx)`, `returnMap(ctx)`, `returnList(ctx)`, `returnValueAs(ctx, type)`, `enforce(ctx, msg)`, and `audit(ctx, msg)` helpers. No constructor is required—`RuleDispatcher` automatically binds `RuleMetadata` onto `ctx.rule()`.
- **Cast-Free Common Helpers vs. Generic Helpers (Janino):** Prefer `argString`, `argMap`, `argList`, `returnString`, `returnMap`, and `returnList` to avoid casts for common types. Janino does not infer generic return types from method parameters, so explicit casts are only needed for custom types with `returnValueAs` or `argAs`, such as `(MyType) returnValueAs(ctx, MyType.class)` or `(MyType) argAs(ctx, 0, MyType.class)`.
- **Action-Aware Enforcement:** Prefer `enforce(ctx, "custom message")` / `ctx.enforce(...)` over throwing exceptions directly. `ctx.enforce(...)` automatically emits an `AuditEvent` and throws `RuleBlockedException` when `action = "BLOCK"`, or logs an audit event without blocking when `action = "AUDIT"` or `"INJECT"`.

### Java Examples

#### 1. `ENTRY` Security Guard Using `AbstractRuleHandler` & `ProcessHelpers`

In `bundle.toml`:

```toml
[[rules]]
id = "block-shell-exec"
class = "java.lang.ProcessBuilder"
method = "start"
when = "ENTRY"
action = "BLOCK"
message = "Blocked shell command execution via ProcessBuilder.start()"
handler = "handlers/BlockShellExecHandler.java"
```

In `handlers/BlockShellExecHandler.java`:

```java
import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.helpers.ProcessHelpers;

import java.util.List;

public final class BlockShellExecHandler extends AbstractRuleHandler {

    @Override
    public void onEnter(InvocationContext ctx) {
        List<String> command = ProcessHelpers.command(ctx.self(), ctx.args());
        if (command.isEmpty()) {
            return;
        }
        Object rawExecutable = command.get(0);
        if (ProcessHelpers.isShell(rawExecutable)) {
            enforce(ctx, "Blocked shell execution '" + rawExecutable + "' by user '" + ctx.currentUser() + "'");
        }
    }
}
```

#### 2. `EXIT` PII Return-Value Redaction (`INJECT`) Using `PiiHelpers`

In `bundle.toml`:

```toml
[[rules]]
id = "redact-customer-ssn"
class = "com.example.CustomerService"
method = "getCustomerProfile"
when = "EXIT"
action = "INJECT"
handler = "handlers/RedactPiiHandler.java"
```

In `handlers/RedactPiiHandler.java`:

```java
import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;
import io.byterules.bootstrap.helpers.PiiHelpers;

import java.util.LinkedHashMap;
import java.util.Map;

public final class RedactPiiHandler extends AbstractRuleHandler {

    @Override
    public void onExit(InvocationContext ctx) {
        Map<?, ?> profile = returnMap(ctx);
        if (profile == null) {
            return;
        }
        Map<Object, Object> redacted = new LinkedHashMap<Object, Object>(profile);
        if (redacted.containsKey("ssn")) {
            redacted.put("ssn", PiiHelpers.maskSsn(redacted.get("ssn")));
        }
        audit(ctx, "[INJECT] Redacted customer SSN for user '" + ctx.currentUser() + "'");
        ctx.setReturnValue(redacted);
    }
}
```

#### 3. Constructor (`<init>`) & Null-Safe Argument Accessors

In `bundle.toml`:

```toml
[[rules]]
id = "audit-socket-construction"
class = "java.net.Socket"
method = "<init>"
params = ["java.lang.String", "int"]
when = "ENTRY"
action = "AUDIT"
mode = "TEST"
message = "Outbound socket connection opened"
handler = "handlers/SocketAuditHandler.java"
```

In `handlers/SocketAuditHandler.java`:

```java
import io.byterules.bootstrap.AbstractRuleHandler;
import io.byterules.bootstrap.InvocationContext;

public final class SocketAuditHandler extends AbstractRuleHandler {

    @Override
    public void onEnter(InvocationContext ctx) {
        if (ctx.hasArgs(2)) {
            enforce(ctx, "Socket connect to " + argString(ctx, 0) + ":" + argLong(ctx, 1, -1));
        }
    }
}
```

### Agent Arguments & Java 21+ Dynamic Attach

Pass one or more bundle directories, `bundle.toml` manifests, or parent directories of bundles separated by `File.pathSeparator` (`:` on Unix, `;` on Windows):

```bash
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=/opt/byterules/bundles,reload=watch,pollMs=1000 -jar app.jar
```

Or via system property `-Dbyterules.bundles=/opt/byterules/bundles`. Supported agent arguments:

- `bundles=<paths>`: Required bundle directories or `bundle.toml` files (also read from `-Dbyterules.bundles`).
- `reload=watch|manual|none` *(default `watch`)*:
  - `watch`: Starts `ReloadTriggerWatcher` to poll `<bundleRoot>/.reload` trigger files for atomic multi-file hot-reload (e.g., `touch /opt/byterules/bundles/.reload`) and allows dynamic `agentmain` reconfiguration.
  - `manual`: Disables file watching; allows `agentmain` re-attach only to reload the originally configured `bundles` paths (refusing path, policy, `auditStderr`, or UDP audit changes).
  - `none`: Disables file watching and rejects all `agentmain` reload or reconfiguration attempts after startup.
- `pollMs=<ms>` *(default `1000`)*: Positive `.reload` trigger-file polling interval in milliseconds.
- `auditStderr=async|sync|off|none` *(default `async`)*: Controls how the agent writes audit events to `stderr` when no custom host primary `AuditSink` is installed via `RuleDispatcher.setAuditSink(...)`.
  - `async`: Installs `AsyncStderrAuditSink` with a bounded `4096`-entry non-blocking `ArrayBlockingQueue` drained in batches of up to `64` items on the single daemon thread `byterules-audit-stderr-writer` (zero formatting on caller threads, throttled drop-summary warnings, graceful shutdown drain).
  - `sync`: Keeps the zero-thread bootstrap `System.err::println` fallback sink on caller threads.
  - `off` / `none`: Suppresses `stderr` audit output using a quiet no-op primary sink (recommended when pairing with `auditUdpPort`).
  - Host applications that call `RuleDispatcher.setAuditSink(...)` before dynamic attach or after `premain` always take precedence and are never overwritten during reconfiguration or `shutdown()`.
- `auditUdpPort=<1..65535|off|none>` *(default `off`)*: Opt-in local UDP audit tap port. When set to `1..65535`, the agent streams compact UTF-8 JSON `AuditEvent` envelopes strictly to `127.0.0.1:<port>` on a non-blocking daemon thread alongside `stderr` (unless `auditStderr=off`) or any application-configured `AuditSink`.
- `auditAppName=<name>` *(optional)*: Application label included in UDP JSON audit envelopes (defaults to the main class/command token from `sun.java.command`).

**Recommended Deployment Profiles:**

- **Development / Kubernetes ConfigMap Hot-Reload:** `bundles=/etc/byterules/bundles,reload=watch`
- **Controlled Production (Explicit Locked-Path Reloads):** `bundles=/etc/byterules/bundles,reload=manual`
- **Strict Immutable Production:** `bundles=/etc/byterules/bundles,reload=none` with a read-only bundle mount and `-XX:+DisableAttachMechanism`

> **Java 21+ Note:** Starting with JDK 21, attaching an agent dynamically after startup (`agentmain`) emits a JVM warning unless `-XX:+EnableDynamicAgentLoading` is passed. Startup attachment via `-javaagent:...` requires no extra flags.

## Request-Scoped & Global Context (`RuleContext`)

Use `RuleContext` from `byterules-bootstrap` to pass principal identity or request attributes into JEXL expressions (`user`, `ruleContext.get('role')`) and `.java` handlers:

```java
try (RuleContext scope = RuleContext.open().withUser("alice").with("role", "USER")) {
    paymentService.transfer(2500.0, "vendor");
}
```

Cross-request state can be stored via `RuleContext.global()`.

## Observability & Runtime Status

- **System Property Marker:** `System.getProperty("byterules.agent.active")` is `"true"` while the agent is initialized.
- **In-JVM Status API:** `ByteRulesStatus.isActive()` and `ByteRulesStatus.current()` return an immutable `AgentStatus` snapshot (active bundle count, rule count, retransformation count, last reload timestamp/error, and `BundleStatus` metadata) merged with five lock-free `LongAdder`-backed cumulative telemetry counters (`getEvaluatedCount()`, `getAuditCount()`, `getBlockedCount()`, `getInjectedCount()`, and `getRuleErrorCount()`). Counters survive hot-reloads (`ByteRulesStatus.update(...)`) and can be zeroed independently with `ByteRulesStatus.resetCounters()` (or together with status via `ByteRulesStatus.reset()`).
- **Structured Auditing (`AuditEvent` & `AuditSink`):** `RuleDispatcher` and `InvocationContext` emit immutable `AuditEvent` instances (`timestamp`, `bundleId`, `ruleId`, `qualifiedRuleId`, `action`, `signature`, `user`, `message`, and `format()`). Register a custom `AuditSink` via `RuleDispatcher.setAuditSink(...)` to route structured events to your logger or telemetry pipeline:

```java
RuleDispatcher.setAuditSink(new AuditSink() {
    @Override
    public void audit(String message) {
        logger.info(message);
    }

    @Override
    public void audit(AuditEvent event) {
        logger.info("rule={} action={} user={} sig={} msg={}",
                event.getQualifiedRuleId(),
                event.getAction(),
                event.getUser(),
                event.getSignature(),
                event.getMessage());
    }
});
```

- **Loopback UDP Audit Tap (`auditUdpPort`):** Enable `auditUdpPort=41234` (and optionally `auditAppName=my-service`) to stream structured `AuditEvent` JSON datagrams strictly to `127.0.0.1:41234`. The UDP sink registers via `RuleDispatcher.addAuditSink(...)`, so `stderr` (set `auditStderr=off` to silence it) and application `RuleDispatcher.setAuditSink(...)` sinks remain active without interference. Each datagram is a single-line UTF-8 JSON object (`schemaVersion: 1`, `pid`, `appName`, `timestamp`, `bundleId`, `ruleId`, `qualifiedRuleId`, `action`, `user`, `signature`, `message`, `truncated`) capped at `8192` bytes for loopback MTU safety.

### IDE Autocomplete & Validation

Use [`schemas/bundle.schema.json`](schemas/bundle.schema.json) for autocomplete and validation in your editor:

- **VS Code (Even Better TOML / Taplo):** Add a schema directive at the top of your `bundle.toml`:
  ```toml
  #:schema ./schemas/bundle.schema.json
  ```
  Or configure `evenBetterToml.schema.associations` in `.vscode/settings.json`.
- **IntelliJ IDEA (TOML / Even Better TOML):** Map `bundle.toml` to `schemas/bundle.schema.json` under **Settings -> Languages & Frameworks -> Schemas and DTDs -> JSON Schema Mappings** (JSON Schema Draft-07).

### Validating Bundles in CI

Validate `bundle.toml` manifests and compile Java (Janino) and JEXL rules without attaching to a target JVM by running a JUnit test using `RuleSetCompiler` (pass `testModeEnabled = true` to also compile `mode = "TEST"` rules):

```java
RuleSetCompiler compiler = new RuleSetCompiler();
CompiledRuleSet compiled = compiler.compile(bundleDir, getClass().getClassLoader(), false);
```

For interactive exploration, diagnostics, and dry-run testing, open your bundle directory in **ByteRules Studio**.

## Scope & Non-Goals

- **In-JVM guardrails, auditing, and fault injection:** ByteRules instruments Java bytecode inside the JVM to enforce security/policy rules, emit structured audit events, and run `TEST`-mode fault injection rules.
- **Not an OS or container sandbox:** ByteRules complements—and does not replace—OS hardening, containers, seccomp, network policies, or IAM/least-privilege controls.
- **Trusted `.java` handlers vs. restricted JEXL:** Janino-compiled `.java` rule handlers execute as full Java code inside the JVM and must be reviewed and treated as trusted code; JEXL rules run under `JexlPermissions.RESTRICTED` for lighter-weight expressions and scripts.
- **No JNI or native syscall interception:** ByteRules operates at the Java bytecode layer and does not intercept native library calls, JNI transitions, or direct OS syscalls.
- **Production hardening defaults:** In production deployments, prefer `reload=none`, `-XX:+DisableAttachMechanism`, and restricted filesystem permissions on bundle directories (see [`SECURITY.md`](SECURITY.md)); optional UDP audit streaming is strictly limited to loopback (`127.0.0.1`).

## Community & Documentation

- [`docs/rule-lifecycle.md`](docs/rule-lifecycle.md) — End-to-end rule lifecycle diagram and runtime architecture deep dive
- [`docs/classloading.md`](docs/classloading.md) — Java rule handler classloading guide (Spring Boot fat JARs, multi-WAR Tomcat, child-first loaders, and hot-reload GC safety)
- [`CHANGELOG.md`](CHANGELOG.md) — Release history and notable changes
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Development setup, conventions, and PR checklist
- [`SECURITY.md`](SECURITY.md) — Security model and vulnerability reporting
- [`LICENSE`](LICENSE) — Apache License 2.0
