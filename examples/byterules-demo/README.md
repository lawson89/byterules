# ByteRules Interactive Demo (`examples/byterules-demo`)

An opt-in Maven module demonstrating ByteRules runtime security, `RuleContext` policy enforcement, `EXIT` return-value injection, `TEST`-mode chaos fault injection, `DebouncedWatchService` hot-reload bundle toggling, JMX reload, and live `AuditSink` streaming.

## Build (Opt-In `-Pdemo` Profile)

Default `mvn test` and `mvn package` skip `examples/byterules-demo`. Build both the agent and the demo uber-JAR with:

```bash
mvn -Pdemo package
```

To run only the demo unit tests:

```bash
mvn -Pdemo -pl examples/byterules-demo -am test
```

## Run Without `-javaagent` (Unprotected Baseline)

Run the demo without attaching ByteRules to observe all attacks succeeding and raw PII being returned:

```bash
java -jar examples/byterules-demo/target/byterules-demo-0.1.0-SNAPSHOT.jar \
  --bundles=examples/byterules-demo/bundles
```

Open http://localhost:8080. Notice the status badge reads `AGENT INACTIVE (UNPROTECTED)`.

## Run With `-javaagent` (Protected Mode)

Attach the shaded `byterules-agent` JAR and point it at the starter bundles:

```bash
java -javaagent:byterules-agent/target/byterules-agent-0.1.0-SNAPSHOT.jar=bundles=examples/byterules-demo/bundles \
  -jar examples/byterules-demo/target/byterules-demo-0.1.0-SNAPSHOT.jar \
  --bundles=examples/byterules-demo/bundles
```

Or run directly from `examples/byterules-demo/` via `exec-maven-plugin`:

```bash
mvn -Pdemo -pl examples/byterules-demo exec:exec
```

## Run With `TEST` Mode Enabled (Chaos Fault Injection)

Rules with `mode = "TEST"` (such as `chaos-testing/bundle.toml`) remain dormant unless `-Dbyterules.test.enabled=true` is passed:

```bash
java -Dbyterules.test.enabled=true \
  -javaagent:byterules-agent/target/byterules-agent-0.1.0-SNAPSHOT.jar=bundles=examples/byterules-demo/bundles \
  -jar examples/byterules-demo/target/byterules-demo-0.1.0-SNAPSHOT.jar \
  --bundles=examples/byterules-demo/bundles
```

## Starter Rule Bundles (`bundles/`)

1. **`jvm-security`** (`io.byterules.demo.jvm-security`):
   - `block-shell-exec` (`classes`, `ENTRY`, `BLOCK`, `.java` handler): blocks `sh`, `bash`, `zsh`, `dash`, `cmd`, `powershell`, `pwsh` in `ProcessBuilder.start()`.
   - `block-remote-jndi` (`supertype = javax.naming.Context`, `ENTRY`, `BLOCK`, inline `expr`): blocks `ldap://`, `ldaps://`, `rmi://` lookups.
   - `audit-suspicious-sql` (`supertype = java.sql.Statement`, `ENTRY`, `AUDIT`, `.jexl` script): audits SQL injection patterns (`OR 1=1`, `UNION SELECT`, `; DROP`, `--`, `/*`) with the active user from `RuleContext`.
2. **`app-policies`** (`io.byterules.demo.app-policies`):
   - `block-unapproved-transfer` (`classes`, `ENTRY`, `BLOCK`, inline `expr`): blocks `PaymentService.transfer` above `1000` unless `ruleContext.get('role') == 'ADMIN'`.
   - `redact-pii-on-exit` (`class_regex`, `EXIT`, `INJECT`, `.java` handler): masks `ssn` to `***-**-<last4>` on `CustomerService.getCustomerProfile(...)` return.
3. **`chaos-testing`** (`io.byterules.demo.chaos-testing`):
   - `inject-service-timeout` (`classes`, `ENTRY`, `TEST`, `INJECT`, `.java` handler): simulates a downstream gateway timeout on `PaymentService.checkGatewayHealth()` when `-Dbyterules.test.enabled=true` is enabled.
