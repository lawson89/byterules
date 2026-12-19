# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.0] - 2026-12-18

### Added
- **Bootstrap Runtime (`byterules-bootstrap`):** Zero-dependency Java 8 bootstrap module featuring `RuleContext` (scoped + global), `InvocationContext` (with null-safe positional accessors `argOrNull`, `hasArgs`, `argString`, `argStringLower`, `argAs`, `argLong`, `argDouble`), `AbstractRuleHandler`, `RuleDispatcher` (fail-open `AUDIT` vs. fail-closed `BLOCK`/`INJECT` isolation), `RuleHandler`, `RuleMetadata`, `AuditEvent`, `RuleBlockedException`, `RuleRegistry`, `AuditSink`, and immutable `ByteRulesStatus` / `AgentStatus` / `BundleStatus`.
- **Shared Bootstrap Helpers (`io.byterules.bootstrap.helpers`):** Zero-dependency `TextHelpers`, `JdbcHelpers`, `HttpHelpers`, `NetHelpers`, `ProcessHelpers`, and `PiiHelpers` usable from both Java handlers and JEXL rules.
- **Bundle-First Configuration (`BundleLoader`):** Self-contained `bundle.toml` manifests with metadata, `SECURITY` / `TEST` mode gating (`-Dbyterules.test.enabled=true`), `AUDIT` / `BLOCK` / `INJECT` actions, path-containment validation, and `schemas/bundle.schema.json` for IDE autocomplete.
- **Dual Rule Compilers:** Multi-file Janino `.java` bundle compiler (`JavaFileRuleCompiler` compiling all bundle sources into a single disposable `ClassLoader`), sandboxed JEXL 3 compiler (`JexlRuleHandler` with `JexlPermissions.RESTRICTED`), and allocation-free `InvocationJexlContext` with built-in helper bindings supporting dynamic `String` return messages for `AUDIT` and `BLOCK` rules.
- **Phase-Aware Instrumentation & Hot Reload:** `ByteBuddyInstrumentationEngine` with phase-aware minimal advice (`ENTRY` / `EXIT` / `BOTH`) and delta class retransformation, `ClassValue`-cached `MatchingRuleRegistry`, `DynamicRuleManager` supporting `classes`, `supertype`, and `class_regex` target matchers, `DebouncedWatchService` file-system watching, and JMX `ByteRulesAgentMXBean` (`io.byterules:type=Agent`).
- **Shaded Agent Packaging:** Self-contained `byterules-agent-0.1.0.jar` relocating third-party dependencies under `io.byterules.shaded.*` and embedding `META-INF/byterules-bootstrap.jar` for automatic Bootstrap ClassLoader injection.
- **Interactive Demo (`examples/byterules-demo`):** Opt-in (`-Pdemo`) web application with starter `jvm-security`, `app-policies`, and `chaos-testing` bundles.
- **Verification & CI:** Forked-JVM `-javaagent` integration test (`ShadedAgentJavaAgentIT`) via `maven-failsafe-plugin` and GitHub Actions CI across Java 8, 11, 17, and 21.
