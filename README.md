# ByteRules

Modern JVM Runtime Injection & Security Agent (Java 8+).

## Modules

- `byterules-bootstrap`: Minimal bootstrap classes (`RuleContext`, `InvocationContext`, `RuleDispatcher`, `RuleHandler`, `RuleRegistry`, `AuditSink`) designed for the bootstrap classloader.
- `byterules-agent`: Bundle-first configuration loader (`BundleLoader`), Janino `.java` handler compiler (`JavaFileRuleCompiler`), sandboxed JEXL 3 handler (`JexlRuleHandler`), atomic `RuleSetCompiler`, Byte Buddy instrumentation (`DynamicRuleManager`), and hot-reload watcher (`DebouncedWatchService`).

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

### Agent Arguments

Pass one or more bundle directories, `bundle.toml` manifests, or parent directories of bundles separated by `File.pathSeparator` (`:` on Unix, `;` on Windows):

```bash
java -javaagent:byterules-agent.jar=bundles=/opt/byterules/bundles,watch=true,debounceMs=150 -jar app.jar
```

Or via system property `-Dbyterules.bundles=/opt/byterules/bundles`.

### IDE Autocomplete & Validation

Use [`schemas/bundle.schema.json`](schemas/bundle.schema.json) for autocomplete and validation in your editor:

- **VS Code (Even Better TOML / Taplo):** Add a schema directive at the top of your `bundle.toml`:
  ```toml
  #:schema ./schemas/bundle.schema.json
  ```
  Or configure `evenBetterToml.schema.associations` in `.vscode/settings.json`.
- **IntelliJ IDEA (TOML / Even Better TOML):** Map `bundle.toml` to `schemas/bundle.schema.json` under **Settings -> Languages & Frameworks -> Schemas and DTDs -> JSON Schema Mappings** (JSON Schema Draft-07).