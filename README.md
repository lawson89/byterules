# ByteRules

Modern JVM Runtime Injection & Security Agent (Java 8+).

ByteRules lets you enforce runtime security guardrails, audit sensitive calls, inject return values, and run controlled chaos tests using self-contained **Rule Bundles** (`bundle.toml` + Janino `.java` handlers + sandboxed JEXL 3 expressions/scripts) with hot-reload support.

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

Build and run the vulnerable demo web app with starter security, policy, and chaos bundles:

```bash
mvn -Pdemo package
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=examples/byterules-demo/bundles \
  -jar examples/byterules-demo/target/byterules-demo-0.1.0.jar \
  --bundles=examples/byterules-demo/bundles
```

See [`examples/byterules-demo/README.md`](examples/byterules-demo/README.md) for full walkthroughs (unprotected baseline, protected mode, and `TEST`-mode chaos injection).

## Modules

- `byterules-bootstrap`: Zero-dependency bootstrap classes (`RuleContext`, `InvocationContext`, `RuleDispatcher`, `RuleHandler`, `RuleRegistry`, `AuditSink`, `ByteRulesStatus`) automatically injected onto the Bootstrap ClassLoader.
- `byterules-agent`: Bundle-first configuration loader (`BundleLoader`), Janino `.java` handler compiler (`JavaFileRuleCompiler`), sandboxed JEXL 3 handler (`JexlRuleHandler`), atomic `RuleSetCompiler`, Byte Buddy instrumentation (`DynamicRuleManager`), JMX MXBean (`ByteRulesAgentMXBean`), and hot-reload watcher (`DebouncedWatchService`).
- `examples/byterules-demo`: Opt-in (`-Pdemo`) interactive web application and starter bundles.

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

[[rules]]
id = "block-high-value-transfer"
classes = ["com.example.PaymentService"]
method = "transfer"
when = "ENTRY"
action = "BLOCK"
message = "High value transfer blocked"
expr = "args[0] != null && args[0] > 500"
```

### Actions & `TEST` Mode Gating

- **Actions:** `AUDIT` (default), `BLOCK`, `INJECT`. Rules inherit `[bundle].default_action` (or `AUDIT` if omitted) and `[bundle].default_mode` (or `SECURITY` if omitted).
- **JEXL Return Values (`AUDIT` / `BLOCK`):** Returning a non-blank `String` triggers the rule using that string as the audit / `SecurityException` message; returning any other truthy value uses the rule's configured `message`; returning `null`, `false`, or a blank `String` takes no action.
- **`TEST` Mode Gating:** Rules with `mode = "TEST"` are ignored by default and only loaded when `-Dbyterules.test.enabled=true` is set.
- **Qualified Rule IDs:** Rules are uniquely identified across bundles as `<bundle.id>:<rule.id>`.

### Agent Arguments & Java 21+ Dynamic Attach

Pass one or more bundle directories, `bundle.toml` manifests, or parent directories of bundles separated by `File.pathSeparator` (`:` on Unix, `;` on Windows):

```bash
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=/opt/byterules/bundles,watch=true,debounceMs=150 -jar app.jar
```

Or via system property `-Dbyterules.bundles=/opt/byterules/bundles`.

> **Java 21+ Note:** Starting with JDK 21, attaching an agent dynamically after startup (`agentmain`) emits a JVM warning unless `-XX:+EnableDynamicAgentLoading` is passed. Startup attachment via `-javaagent:...` requires no extra flags.

## Request-Scoped & Global Context (`RuleContext`)

Use `RuleContext` from `byterules-bootstrap` to pass principal identity or request attributes into JEXL expressions (`ctx.currentUser()`, `ruleContext.get('role')`) and `.java` handlers:

```java
try (RuleContext scope = RuleContext.open().withUser("alice").with("role", "USER")) {
    paymentService.transfer(2500.0, "vendor");
}
```

Cross-request state can be stored via `RuleContext.global()`.

## Observability & Runtime Status

- **System Property Marker:** `System.getProperty("byterules.agent.active")` is `"true"` while the agent is initialized.
- **In-JVM Status API:** `ByteRulesStatus.isActive()` and `ByteRulesStatus.current()` return an immutable `AgentStatus` snapshot (active bundle count, rule count, retransformation count, last reload timestamp/error, and `BundleStatus` metadata).
- **JMX MXBean:** Registered at `io.byterules:type=Agent`, exposing live status attributes and a `reload()` operation.
- **Custom Audit Sink:** Call `RuleDispatcher.setAuditSink(AuditSink)` to route `AUDIT` events to your application logger or security telemetry pipeline.

### IDE Autocomplete & Validation

Use [`schemas/bundle.schema.json`](schemas/bundle.schema.json) for autocomplete and validation in your editor:

- **VS Code (Even Better TOML / Taplo):** Add a schema directive at the top of your `bundle.toml`:
  ```toml
  #:schema ./schemas/bundle.schema.json
  ```
  Or configure `evenBetterToml.schema.associations` in `.vscode/settings.json`.
- **IntelliJ IDEA (TOML / Even Better TOML):** Map `bundle.toml` to `schemas/bundle.schema.json` under **Settings -> Languages & Frameworks -> Schemas and DTDs -> JSON Schema Mappings** (JSON Schema Draft-07).

## Community & Documentation

- [`CHANGELOG.md`](CHANGELOG.md) — Release history and notable changes
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Development setup, conventions, and PR checklist
- [`SECURITY.md`](SECURITY.md) — Security model and vulnerability reporting
- [`LICENSE`](LICENSE) — Apache License 2.0
