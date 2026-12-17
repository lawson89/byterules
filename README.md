# ByteRules

Modern JVM Runtime Injection & Security Agent (Java 8+).

## Modules

- `byterules-bootstrap`: Minimal bootstrap classes (`AgentContext`, `InvocationContext`, `RuleDispatcher`, `RuleHandler`, `RuleRegistry`, `AuditSink`) designed for the bootstrap classloader.
- `byterules-agent`: Rule configuration loader (`TomlRuleLoader`), Janino `.java` handler compiler (`JavaFileRuleCompiler`), sandboxed JEXL 3 handler (`JexlRuleHandler`), and atomic `RuleSetCompiler`.

## Rule Configuration (`rules.toml`)

Rules are defined under `[[rules]]` in TOML:

```toml
[[rules]]
id = "block-high-value-transfer"
classes = ["com.example.PaymentService"]
method = "transfer"
when = "ENTRY"
mode = "SECURITY"
action = "BLOCK"
message = "High value transfer blocked"
expr = "args[0] != null && args[0] > 500"
```

### `TEST` Mode Gating

Rules with `mode = "TEST"` are ignored by default and only loaded when `-Dbyterules.test.enabled=true` is set.

### IDE Autocomplete & Validation

Use [`schemas/rules.schema.json`](schemas/rules.schema.json) for autocomplete and validation in your editor:

- **VS Code (Even Better TOML / Taplo):** Add a schema directive at the top of your `rules.toml`:
  ```toml
  #:schema ./schemas/rules.schema.json
  ```
  Or configure `evenBetterToml.schema.associations` in `.vscode/settings.json`.
- **IntelliJ IDEA (TOML / Even Better TOML):** Map `rules.toml` to `schemas/rules.schema.json` under **Settings -> Languages & Frameworks -> Schemas and DTDs -> JSON Schema Mappings** (JSON Schema Draft-07).
