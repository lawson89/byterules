# Spring Boot 4 JDBC & Principal Audit Bundle

A reusable, zero-dependency ByteRules rule bundle (`io.byterules.bundles.spring-boot-4-jdbc-audit`) for **Spring Boot 4** applications (Spring Framework 7, Spring Security 7, Jakarta Servlet 6.1, and JDBC / HikariCP).

## What It Captures

| Rule ID | Target | Phase | Purpose |
| --- | --- | --- | --- |
| `capture-spring-security-principal` | `SecurityContext.setAuthentication` | `ENTRY` | Reflectively extracts `Authentication.getName()`, `isAuthenticated()`, and `getAuthorities()` into `RuleContext`. |
| `clear-spring-security-principal` | `SecurityContextHolderStrategy.clearContext` | `ENTRY` | Clears `user` and `principal.*` attributes from `RuleContext`. |
| `capture-servlet-request-context` | `FrameworkServlet.processRequest` | `BOTH` | Captures `http.method`, `http.uri`, `http.clientIp`, and fallback `getUserPrincipal()` / `getRemoteUser()` on `ENTRY`; cleans up `http.*`, `principal.*`, and `user` on the outermost `EXIT`. |
| `capture-prepared-sql` | `Connection.prepareStatement`, `prepareCall` | `EXIT` | Stores the returned `Statement -> SQL` mapping in a weak-keyed, GC-safe cache (`JdbcSqlCache`). |
| `audit-jdbc-execution` | `Statement.execute*`, `executeBatch*`, `executeLarge*`, `addBatch` | `BOTH` | Emits structured audit events with `op`, `prepared`, `write`, `suspicious=true`, `schema`, `catalog`, HTTP metadata, `authorities`, and single-line SQL. |
| `audit-jdbc-transactions` | `Connection.commit`, `rollback` | `BOTH` | Audits transaction boundaries (including savepoint rollbacks) with `schema`, `catalog`, HTTP metadata, and active user principal. |

### RuleContext Attributes

- `user`: Active principal name (tagged automatically onto `AuditEvent.getUser()`).
- `principal.source`: `spring-security` or `jakarta-servlet`.
- `principal.authenticated`: Boolean from Spring Security `Authentication.isAuthenticated()`.
- `principal.authorities`: Comma-separated list of granted authority names.
- `http.method`, `http.uri`, `http.clientIp`: Request metadata extracted via `HttpHelpers`.

## Usage

Attach the ByteRules agent to your Spring Boot 4 application:

```bash
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=bundles/spring-boot-4-jdbc-audit,auditUdpPort=9876,auditAppName=my-spring-boot-4-app -jar my-app.jar
```

### Live Audit Viewer (ByteRules Studio)

1. Launch ByteRules Studio (`java -jar byterules-studio/target/byterules-studio-0.1.0.jar`).
2. Open the **Live Audit Viewer** tab and listen on UDP port `9876` (loopback `127.0.0.1`).
3. Every JDBC query and transaction event will stream in real time with its active user principal, HTTP request metadata, and SQL text.

### Validate the Bundle

Open `bundles/spring-boot-4-jdbc-audit` in **ByteRules Studio** to browse, validate, and dry-run its rules, or compile it programmatically via `BundleLoader` and `RuleSetCompiler`.

## Architecture Notes

- **Zero compile-time Spring/Jakarta dependencies**: All Spring Security and Jakarta Servlet inspections use reflection and `io.byterules.bootstrap.helpers.HttpHelpers`, so this bundle compiles cleanly under `RuleSetCompiler` and ByteRules Studio without Spring or Servlet JARs on the classpath.
- **Hot-reload safe SQL cache**: `JdbcSqlCache` stores a synchronized `WeakHashMap<Object, String>` in `RuleContext.global()` using JDK-only types to avoid leaking a `BundleClassLoader` across reloads.
- **HikariCP / driver proxy deduplication**: Reentrancy depth counters (`jdbc.depth`, `jdbc.tx.depth`, `http.depth`) ensure only the outermost call emits an audit event or clears pooled-thread request context.
