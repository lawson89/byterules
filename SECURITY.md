# Security Policy

## Supported Versions

| Version | Supported |
| ------- | --------- |
| 0.1.x   | Yes       |

## Reporting a Vulnerability

Please **do not** report security vulnerabilities through public GitHub issues.

Instead, report vulnerabilities privately via **GitHub Security Advisories** (the **Security -> Advisories -> Report a vulnerability** button on this repository). Please include:

- A clear description of the issue and affected component (`byterules-bootstrap`, `byterules-agent`, or bundle parsing/compilation)
- Minimal reproduction steps or a proof-of-concept bundle/test case
- Affected Java version(s) and ByteRules version

We will acknowledge receipt promptly and coordinate a fix and advisory before public disclosure.

## ByteRules Security Model & Trust Boundaries

ByteRules is designed with defense-in-depth for rule evaluation and bundle loading:

1. **Sandboxed JEXL 3 Expressions & Scripts (`JexlPermissions.RESTRICTED`)**
   - Inline `expr` and `.jexl` scripts are compiled with `JexlPermissions.RESTRICTED`, preventing arbitrary reflection, `System.exit`, `Runtime.exec`, or unauthorized class instantiation.
   - Rules have read access to `InvocationContext` (`ctx`), `RuleContext` (`ruleContext`), `self`, `args`, `returnValue`, and `thrown`.
2. **Janino `.java` Handlers (Trusted Code Boundary)**
   - Java handler files (`handler = "handlers/MyHandler.java"`) are compiled to JVM bytecode via Janino and execute with full JVM privileges. Only load rule bundles from trusted, access-controlled directories.
3. **Bundle Path Containment (`BundleLoader`)**
   - Relative paths for `handler`, `script`, and `icon` in `bundle.toml` are validated to prevent path traversal outside the bundle directory.
4. **`TEST`-Mode Gating**
   - Rules with `mode = "TEST"` (such as test-only exception/fault injection or stubbing rules) are ignored unless `-Dbyterules.test.enabled=true` is explicitly set on the JVM.
5. **Bootstrap & Shaded Dependency Isolation**
   - `byterules-bootstrap` is injected onto the Bootstrap ClassLoader so instrumented JDK and application classes can dispatch cleanly without leaking agent internals.
   - Third-party agent dependencies (Byte Buddy, Janino, JEXL 3, TomlJ, ANTLR) are relocated under `io.byterules.shaded.*`.
6. **Read-Only JMX Observability (`jmx=true|false`)**
   - The `io.byterules:type=Agent` MXBean is strictly read-only (status and metrics attributes only; no `reload()` or rule-mutation operations are exposed).
   - Operators who do not want any JMX MBean registered in production can disable registration completely via `jmx=false`.
7. **Reload Policy & Production Hardening (`reload=watch|manual|none`)**
   - `reload=watch` (default) enables `DebouncedWatchService` and dynamic `agentmain` reconfiguration for local development or ConfigMap-driven hot-reload.
   - `reload=manual` disables file watching and restricts `agentmain` re-attach strictly to reloading the originally configured bundle paths, refusing attempts to swap paths, enable watching, or alter JMX settings.
   - `reload=none` disables file watching and rejects all `agentmain` reload/reconfiguration calls after initial startup. For maximum production immutability, combine `reload=none` (and optionally `jmx=false`) with read-only bundle volume mounts and the JVM flag `-XX:+DisableAttachMechanism`.
8. **Opt-In Loopback-Only UDP Audit Tap (`auditUdpPort` / `auditAppName`)**
   - The UDP audit sink is disabled by default and only accepts a port number (`1..65535`), hardcoding the destination to `127.0.0.1` so audit telemetry (which may contain SQL snippets, usernames, or method signatures) cannot be directed to remote hosts.
   - Events are queued into a bounded non-blocking `ArrayBlockingQueue` (capacity `1024`) and sent on a single daemon thread wrapped in `RuleDispatcher.runAsAgent(...)`, ensuring instrumented application threads never block and `java.net.DatagramSocket` rules cannot cause infinite recursion.
   - Under `reload=manual` and `reload=none`, `agentmain` attempts to alter `auditUdpPort` or `auditAppName` are rejected.
