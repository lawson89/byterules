# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Removed
- **Standalone Offline Validation CLI (`io.byterules.agent.cli`):** Removed `ByteRulesCli`, `BundleValidator`, `BundleValidatorTest`, and the `Main-Class` entry from the shaded `byterules-agent` JAR manifest to simplify the agent. Use ByteRules Studio or validate bundles directly via `BundleLoader` and `RuleSetCompiler` instead.

### Changed
- **Trigger-File Hot-Reload (`.reload`):** Replaced recursive `DebouncedWatchService` directory watching (`debounceMs`) with `ReloadTriggerWatcher` polling `<bundleRoot>/.reload` trigger files on a configurable `pollMs` interval (default `1000` ms). This makes multi-file edits atomic, works reliably across read-only mounts and multiple JVMs, and avoids recursive `WatchService` complexity.
- **Demo & Studio Integration:** `examples/byterules-demo` `BundleManager` now touches `<bundlesDir>/.reload` after toggling bundles, and `byterules-studio` adds a **Trigger Reload** toolbar button and `File -> Trigger Reload` (`Ctrl/Cmd+Shift+R`) action backed by `ReloadTriggerHelper` (keeping editor Save / Save All atomic).

## [0.1.0] - 2026-12-18

### Added
- **Bootstrap Runtime (`byterules-bootstrap`):** Zero-dependency Java 8 bootstrap module featuring `RuleContext` (scoped + global), `InvocationContext` (with null-safe positional accessors `argOrNull`, `hasArgs`, `argString`, `argStringLower`, `argAs`, `argLong`, `argDouble`), `AbstractRuleHandler`, `RuleDispatcher` (fail-open `AUDIT` vs. fail-closed `BLOCK`/`INJECT` isolation), `RuleHandler`, `RuleMetadata`, `AuditEvent`, `RuleBlockedException`, `RuleRegistry`, `AuditSink`, and immutable `ByteRulesStatus` / `AgentStatus` / `BundleStatus`.
- **Shared Bootstrap Helpers (`io.byterules.bootstrap.helpers`):** Zero-dependency `TextHelpers`, `JdbcHelpers`, `HttpHelpers`, `NetHelpers`, `ProcessHelpers`, and `PiiHelpers` usable from both Java handlers and JEXL rules.
- **Bundle-First Configuration (`BundleLoader`):** Self-contained `bundle.toml` manifests with metadata, `SECURITY` / `TEST` mode gating (`-Dbyterules.test.enabled=true`), `AUDIT` / `BLOCK` / `INJECT` actions, path-containment validation, and `schemas/bundle.schema.json` for IDE autocomplete.
- **Dual Rule Compilers:** Multi-file Janino `.java` bundle compiler (`JavaFileRuleCompiler` compiling all bundle sources into a single disposable `ClassLoader`), sandboxed JEXL 3 compiler (`JexlRuleHandler` with `JexlPermissions.RESTRICTED`), and allocation-free `InvocationJexlContext` with built-in helper bindings supporting dynamic `String` return messages for `AUDIT` and `BLOCK` rules.
- **Phase-Aware Instrumentation & Hot Reload:** `ByteBuddyInstrumentationEngine` with phase-aware minimal advice (`ENTRY` / `EXIT` / `BOTH`) and delta class retransformation, `ClassValue`-cached `MatchingRuleRegistry`, `DynamicRuleManager` supporting `classes`, `supertype`, and `class_regex` target matchers, and `DebouncedWatchService` file-system watching.
- **Reload Policies & Read-Only JMX (`ReloadPolicy`, `ByteRulesRuntime`, `ByteRulesAgentMXBean`):** Explicit `reload=watch|manual|none` policies (dev hot-reload vs. strict production) and read-only JMX observability (`io.byterules:type=Agent`, configurable via `jmx=true|false`).
- **Offline Validation CLI (`ByteRulesCli` / `BundleValidator`):** Standalone `java -jar byterules-agent-0.1.0.jar --validate ...` with bootstrap JAR isolation and `--test-mode` flag support.
- **Loopback UDP Audit Sink (`UdpAuditSink`, `AuditEventJsonSerializer`, `CompositeAuditSink`):** Opt-in, non-blocking, strictly-loopback (`127.0.0.1`) UDP audit fan-out (`auditUdpPort`, `auditAppName`) with bounded queue and schema-v1 JSON datagrams.
- **Shaded Agent Packaging:** Self-contained `byterules-agent-0.1.0.jar` relocating third-party dependencies under `io.byterules.shaded.*` and embedding `META-INF/byterules-bootstrap.jar` for automatic Bootstrap ClassLoader injection.
- **ByteRules Studio (`byterules-studio`):** Opt-in (`-Pstudio`) Java 8 Swing + FlatLaf desktop companion featuring the Bundle Explorer, Rule Authoring Workbench (`RSyntaxTextArea` + diagnostics), Scaffolding Wizards (`New Bundle` / `New Rule`), In-Process Dry-Run Tester, and Live UDP Audit Viewer (filtering, pause/resume, CSV/JSONL export).
- **Interactive Demo (`examples/byterules-demo`):** Opt-in (`-Pdemo`) web application with starter `jvm-security`, `app-policies`, and `test-rules` bundles.
- **Verification & CI:** Forked-JVM `-javaagent` integration test (`ShadedAgentJavaAgentIT`) via `maven-failsafe-plugin` and GitHub Actions CI running `mvn -B verify` plus testing and packaging `-Pdemo` and `-Pstudio` across Java 8, 11, 17, and 21.
