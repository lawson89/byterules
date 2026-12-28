# ByteRules

Modern JVM Runtime Injection & Security Agent (Java 8+).

ByteRules lets you enforce runtime security guardrails, audit sensitive calls, inject return values, and run `TEST`-mode test rules (exception/fault injection and return-value stubbing during tests) using self-contained **Rule Bundles** (`bundle.toml` + Janino `.java` handlers + sandboxed JEXL 3 expressions/scripts) with phase-aware Byte Buddy instrumentation, structured auditing, and hot-reload support.

## Quickstart

### Build & Verify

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

- **Zero instrumentation on non-matched classes:** `ByteBuddyInstrumentationEngine` only transforms types matching active `classes`, `supertype`, or `class_regex` specs; unmatched JDK and application classes incur zero bytecode overhead.
- **Phase-aware minimal Byte Buddy advice:** Entry-only rules attach entry-only advice (`MethodEntryAdvice`), and exit-only rules attach exit-only advice—avoiding unnecessary `@Advice.Enter`/`@Advice.Exit` boxing or return-value capture when not needed.
- **`ClassValue`-cached target resolution:** `MatchingRuleRegistry` caches resolved handler lists per target `Class<?>` using `java.lang.ClassValue` (GC-safe across classloader unloads) instead of scanning rules on every invocation.
- **Allocation-free JEXL & bounded helper caches:** `InvocationJexlContext` exposes `self`, `args`, `ret`, `thrown`, `user`, `rule`, and helper bindings directly without per-call `HashMap` allocation; `TextHelpers` uses a bounded regex `Pattern` cache, and `NetHelpers` performs IPv4/IPv6 CIDR checks without DNS lookups.
- **Delta class retransformation on hot reload:** Reloading a bundle swaps the active `RuleRegistry` atomically and only retransforms classes whose target matchers or phases actually changed.

## Architecture & Project Structure

ByteRules is organized as a two-module Maven build targeting Java 8 (`--release 8`), plus opt-in `byterules-studio` (desktop companion) and `examples/byterules-demo` modules, and a JSON Schema for editor support:

```text
byterules/
├── byterules-bootstrap/                  # Injected onto the Bootstrap ClassLoader
│   └── src/main/java/io/byterules/bootstrap/
│       ├── AbstractRuleHandler.java      # Convenience base class with null-safe arg & enforce/audit helpers
│       ├── AgentStatus.java              # Immutable snapshot of active bundles, rules, & reload state
│       ├── AuditEvent.java               # Structured audit event (timestamp, rule, action, user, signature)
│       ├── AuditSink.java                # Functional sink receiving formatted or structured audit events
│       ├── BundleStatus.java             # Immutable per-bundle status & metadata
│       ├── ByteRulesStatus.java          # In-JVM status API (isActive(), current())
│       ├── CompositeAuditSink.java       # Fan-out AuditSink delegating to multiple sinks safely
│       ├── InvocationContext.java        # Per-call context, return override, audit(), & enforce()
│       ├── RuleBlockedException.java     # SecurityException carrying bundleId & ruleId on BLOCK
│       ├── RuleContext.java              # Scoped (AutoCloseable) & global context key/value store
│       ├── RuleDispatcher.java           # Central Byte Buddy advice target & failure-isolation boundary
│       ├── RuleHandler.java              # Handler SPI (metadata(), onEnter(), onExit())
│       ├── RuleMetadata.java             # Immutable rule identity, action, and effective message
│       ├── RuleRegistry.java             # Hot-swappable handler lookup contract
│       └── helpers/                      # Shared zero-dependency helpers (Java & JEXL)
│           ├── HttpHelpers.java          # Duck-typed HTTP method, URI, header, query, & client IP access
│           ├── JdbcHelpers.java          # SQL extraction, write/injection detection, & schema/catalog
│           ├── NetHelpers.java           # Host/port/scheme extraction, loopback/private CIDR, & IMDS checks
│           ├── PiiHelpers.java           # Email, SSN, credit card masking & map key redaction
│           ├── ProcessHelpers.java       # ProcessBuilder/Runtime command extraction & shell detection
│           └── TextHelpers.java          # Null-safe blank, case-insensitive match, & cached regex helpers
├── byterules-agent/                      # Shaded -javaagent / AgentMain implementation
│   └── src/main/java/io/byterules/agent/
│       ├── AgentConfig.java              # Parses agent args (bundles, reload, jmx, auditUdpPort, auditAppName) & -Dbyterules.* properties
│       ├── ByteRulesAgent.java           # premain / agentmain entry points & bootstrap JAR injection
│       ├── ByteRulesRuntime.java         # Coordinates DynamicRuleManager, read-only JMX, & reload policy
│       ├── ReloadPolicy.java             # WATCH | MANUAL | NONE reload policy enum
│       ├── audit/
│       │   ├── AuditEventJsonSerializer.java # Bounds-checked schema-v1 JSON datagram serializer
│       │   └── UdpAuditSink.java         # Non-blocking, loopback-only (127.0.0.1) UDP audit sink
│       ├── config/
│       │   ├── BundleLoader.java         # Parses & validates bundle.toml manifests (TomlJ)
│       │   ├── BundleMetadata.java       # Bundle id, version, defaults, & icon resolution
│       │   ├── BundleSet.java            # Loaded collection of bundles with TEST-mode filtering
│       │   ├── HandlerSource.java        # Discriminated source (.java, inline JEXL expr, .jexl script)
│       │   ├── RuleAction.java           # AUDIT | BLOCK | INJECT
│       │   ├── RuleDefinition.java       # Parsed [[rules]] entry
│       │   ├── RuleMode.java             # SECURITY | TEST
│       │   ├── RuleWhen.java             # ENTRY | EXIT | BOTH
│       │   └── TargetMatcherSpec.java    # classes / supertype / class_regex / method / params matcher
│       ├── compiler/
│       │   ├── CompiledRule.java         # BundleMetadata + RuleDefinition + compiled RuleHandler
│       │   ├── CompiledRuleSet.java      # Atomic compiled bundle set & MatchingRuleRegistry
│       │   ├── InvocationJexlContext.java# Allocation-free JexlContext backed by InvocationContext
│       │   ├── JavaFileRuleCompiler.java # Multi-file bundle .java compilation in-memory with Janino
│       │   ├── JexlEngineFactory.java    # Restricted JEXL 3 engine (io.byterules.bootstrap.*)
│       │   ├── JexlRuleHandler.java      # Evaluates JEXL expressions/scripts & enforces actions
│       │   ├── MatchingRuleRegistry.java # ClassValue-cached runtime matcher for target classes & params
│       │   ├── PhaseAwareRuleHandler.java# Wraps RuleHandler to dispatch only on configured RuleWhen
│       │   └── RuleSetCompiler.java      # Compiles all enabled bundles into a CompiledRuleSet
│       ├── runtime/
│       │   ├── ByteBuddyInstrumentationEngine.java # Phase-aware transformer & delta retransformation
│       │   ├── DynamicRuleManager.java   # Atomic reload, status publishing, & rollback on failure
│       │   ├── ConstructorAdvice.java / ConstructorExitAdvice.java
│       │   ├── MethodEntryAdvice.java / VoidMethodAdvice.java / VoidMethodExitAdvice.java
│       │   ├── NonVoidMethodAdvice.java / NonVoidMethodExitAdvice.java
│       │   └── TargetKey.java / TargetKeyOffsetMapping.java
│       ├── watch/
│       │   └── DebouncedWatchService.java# Recursive WatchService for bundle.toml, handlers/, scripts/
│       ├── cli/
│       │   ├── ByteRulesCli.java         # Standalone java -jar entrypoint with bootstrap JAR isolation
│       │   └── BundleValidator.java      # Offline bundle.toml & rule compilation validator
│       └── jmx/
│           ├── ByteRulesAgentMXBean.java # Read-only JMX observability interface (io.byterules:type=Agent)
│           └── ByteRulesJmxRegistrar.java# Registers/unregisters the read-only MXBean
├── byterules-studio/                     # Opt-in (-Pstudio) Swing + FlatLaf desktop companion
├── examples/byterules-demo/              # Opt-in (-Pdemo) vulnerable web app & starter bundles
└── schemas/bundle.schema.json            # JSON Schema (Draft-07) for bundle.toml IDE autocomplete
```

- **`byterules-bootstrap`**: Zero-dependency runtime SPI automatically appended to the Bootstrap ClassLoader so instrumented JDK and application classes can invoke `RuleDispatcher`, `RuleContext`, and `ByteRulesStatus` without classloader leaks.
- **`byterules-agent`**: Shaded agent JAR (Byte Buddy, Janino, Apache Commons JEXL 3, TomlJ) with phase-aware instrumentation (attaching entry-only, exit-only, or entry+exit Byte Buddy advice per matched method), `ClassValue`-cached target resolution in `MatchingRuleRegistry`, and atomic `RuleSetCompiler` swaps.
- **`byterules-studio`**: Opt-in (`-Pstudio`) Swing + FlatLaf desktop companion featuring the Bundle Explorer, Rule Authoring Workbench (`RSyntaxTextArea` + diagnostics), Scaffolding Wizards (`New Bundle` / `New Rule`), In-Process Dry-Run Tester, and Live Loopback UDP Audit Viewer.
- **`examples/byterules-demo`**: Interactive demo application with starter `jvm-security`, `app-policies`, and `test-rules` bundles.

### ByteRules Studio (Optional Desktop Companion)

Build and launch the standalone desktop companion with:

```bash
mvn -Pstudio package
java -jar byterules-studio/target/byterules-studio-0.1.0.jar --bundles examples/byterules-demo/bundles --port 41234
```

See [byterules-studio/README.md](byterules-studio/README.md) for full details on pairing Studio with `-javaagent:byterules-agent.jar=bundles=...,auditUdpPort=41234`.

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

- **Class Targeting** (at least one required):
  - `class = "com.example.Foo"` — Single exact fully-qualified class name (mutually exclusive with `classes`).
  - `classes = ["com.example.Foo", ...]` — Exact fully-qualified class names (mutually exclusive with `class`).
  - `supertype = "javax.naming.Context"` — Matches any class or interface assignable to the given supertype.
  - `class_regex = 'com\.example\.service\..*Service'` — Matches class names against a Java regular expression.
- **Method & Constructor Targeting** (specify either `method` or `methods`):
  - `method = "transfer"` — Exact method name, or `"<init>"` to instrument constructors.
  - `methods = ["execute", "executeQuery", "executeUpdate"]` — Non-empty list of method names (and/or `"<init>"`) sharing the same rule handler.
  - `params = [...]` *(optional)* — Exact parameter type list for overload disambiguation (e.g., `[]` for a no-arg method, `["java.lang.String", "*"]` where `"*"` acts as a single-parameter wildcard). Omit `params` to match all overloads.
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
| `ctx` | `InvocationContext` | Full invocation context (`ctx.argOrNull(i)`, `ctx.argString(i)`, `ctx.argDouble(i, def)`, `ctx.audit(...)`, `ctx.enforce(...)`, `ctx.setReturnValue(...)`) |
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
- **Multi-File Bundle Compilation:** All `.java` files within a bundle (e.g., `handlers/` and sibling helper classes) are compiled together into a single disposable `ClassLoader` per bundle reload, so handlers can import and share bundle-local helper classes while remaining hot-reload GC-able.
- **`AbstractRuleHandler` Helpers:** Extend `AbstractRuleHandler` for concise `argOrNull(ctx, i)`, `argString(ctx, i)`, `argAs(ctx, i, type)`, `argLong(ctx, i, def)`, `argDouble(ctx, i, def)`, `returnValueAs(ctx, type)`, `enforce(ctx, msg)`, and `audit(ctx, msg)` helpers. No constructor is required—`RuleDispatcher` automatically binds `RuleMetadata` onto `ctx.rule()`.
- **Explicit Casts on Generic Helpers (Janino):** Janino does not infer generic return types from method parameters—always add an explicit cast when calling `returnValueAs` or `argAs`, such as `(Map<?, ?>) returnValueAs(ctx, Map.class)` or `(MyType) argAs(ctx, 0, MyType.class)`.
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
        Map<?, ?> profile = (Map<?, ?>) returnValueAs(ctx, Map.class);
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
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=/opt/byterules/bundles,reload=watch,jmx=true,debounceMs=150 -jar app.jar
```

Or via system property `-Dbyterules.bundles=/opt/byterules/bundles`. Supported agent arguments:

- `bundles=<paths>`: Required bundle directories or `bundle.toml` files (also read from `-Dbyterules.bundles`).
- `reload=watch|manual|none` *(default `watch`)*:
  - `watch`: Starts `DebouncedWatchService` to recursively monitor `bundle.toml`, `handlers/`, and `scripts/` for live hot-reload and allows dynamic `agentmain` reconfiguration.
  - `manual`: Disables file watching; allows `agentmain` re-attach only to reload the originally configured `bundles` paths (refusing path, policy, or JMX changes).
  - `none`: Disables file watching and rejects all `agentmain` reload or reconfiguration attempts after startup.
- `jmx=true|false` *(default `true`)*: Controls whether the strictly read-only `io.byterules:type=Agent` MXBean is registered.
- `debounceMs=<ms>` *(default `150`)*: Positive file-watch debounce interval in milliseconds.
- `auditUdpPort=<1..65535|off|none>` *(default `off`)*: Opt-in local UDP audit tap port. When set to `1..65535`, the agent streams compact UTF-8 JSON `AuditEvent` envelopes strictly to `127.0.0.1:<port>` on a non-blocking daemon thread alongside `stderr` or any application-configured `AuditSink`.
- `auditAppName=<name>` *(optional)*: Application label included in UDP JSON audit envelopes (defaults to the main class/command token from `sun.java.command`).
- `watch=true|false`: Backwards-compatible alias (`watch=true` -> `reload=watch`, `watch=false` -> `reload=manual`; cannot be combined with `reload=`).

**Recommended Deployment Profiles:**

- **Development / Kubernetes ConfigMap Hot-Reload:** `bundles=/etc/byterules/bundles,reload=watch`
- **Controlled Production (Explicit Locked-Path Reloads):** `bundles=/etc/byterules/bundles,reload=manual`
- **Strict Immutable Production:** `bundles=/etc/byterules/bundles,reload=none,jmx=false` (optional `jmx=true` for read-only metrics) with a read-only bundle mount and `-XX:+DisableAttachMechanism`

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
- **In-JVM Status API:** `ByteRulesStatus.isActive()` and `ByteRulesStatus.current()` return an immutable `AgentStatus` snapshot (active bundle count, rule count, retransformation count, last reload timestamp/error, and `BundleStatus` metadata).
- **JMX MXBean:** Registered at `io.byterules:type=Agent` (unless `jmx=false` is set), exposing strictly read-only status and metrics attributes (no `reload` or mutation operations).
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

- **Loopback UDP Audit Tap (`auditUdpPort`):** Enable `auditUdpPort=41234` (and optionally `auditAppName=my-service`) to stream structured `AuditEvent` JSON datagrams strictly to `127.0.0.1:41234`. The UDP sink registers via `RuleDispatcher.addAuditSink(...)` (or `CompositeAuditSink` for manual fan-out), so `stderr` and application `RuleDispatcher.setAuditSink(...)` sinks remain active without interference. Each datagram is a single-line UTF-8 JSON object (`schemaVersion: 1`, `pid`, `appName`, `timestamp`, `bundleId`, `ruleId`, `qualifiedRuleId`, `action`, `user`, `signature`, `message`, `truncated`) capped at `8192` bytes for loopback MTU safety.

### IDE Autocomplete & Validation

Use [`schemas/bundle.schema.json`](schemas/bundle.schema.json) for autocomplete and validation in your editor:

- **VS Code (Even Better TOML / Taplo):** Add a schema directive at the top of your `bundle.toml`:
  ```toml
  #:schema ./schemas/bundle.schema.json
  ```
  Or configure `evenBetterToml.schema.associations` in `.vscode/settings.json`.
- **IntelliJ IDEA (TOML / Even Better TOML):** Map `bundle.toml` to `schemas/bundle.schema.json` under **Settings -> Languages & Frameworks -> Schemas and DTDs -> JSON Schema Mappings** (JSON Schema Draft-07).

### Validating Bundles in CI

Run the shaded agent JAR in offline validation mode to verify `bundle.toml` manifests and compile all Java (Janino) and JEXL rules without attaching to a target JVM:

```bash
# Validate all bundles in a directory (production rules)
java -jar byterules-agent-0.1.0.jar --validate ./bundles

# Also compile mode = "TEST" rules
java -jar byterules-agent-0.1.0.jar --validate --test-mode ./bundles
```

Exit codes: `0` on success, `1` on configuration or compilation errors (or if zero bundles are found), and `2` on invalid CLI arguments.

## Scope & Non-Goals

- **In-JVM guardrails, auditing, and fault injection:** ByteRules instruments Java bytecode inside the JVM to enforce security/policy rules, emit structured audit events, and run `TEST`-mode fault injection rules.
- **Not an OS or container sandbox:** ByteRules complements—and does not replace—OS hardening, containers, seccomp, network policies, or IAM/least-privilege controls.
- **Trusted `.java` handlers vs. restricted JEXL:** Janino-compiled `.java` rule handlers execute as full Java code inside the JVM and must be reviewed and treated as trusted code; JEXL rules run under `JexlPermissions.RESTRICTED` for lighter-weight expressions and scripts.
- **No JNI or native syscall interception:** ByteRules operates at the Java bytecode layer and does not intercept native library calls, JNI transitions, or direct OS syscalls.
- **Production hardening defaults:** In production deployments, prefer `reload=none`, `jmx=false`, `-XX:+DisableAttachMechanism`, and restricted filesystem permissions on bundle directories (see [`SECURITY.md`](SECURITY.md)); optional UDP audit streaming is strictly limited to loopback (`127.0.0.1`).

## Community & Documentation

- [`CHANGELOG.md`](CHANGELOG.md) — Release history and notable changes
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Development setup, conventions, and PR checklist
- [`SECURITY.md`](SECURITY.md) — Security model and vulnerability reporting
- [`LICENSE`](LICENSE) — Apache License 2.0
