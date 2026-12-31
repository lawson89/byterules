# Contributing to ByteRules

Thank you for your interest in contributing to ByteRules!

## Prerequisites

- **JDK:** Java 8, 11, 17, or 21 (bytecode targets Java 8)
- **Maven:** Apache Maven 3.8+

## Building & Testing

```bash
# Build, run unit tests, shade agent JAR, and run forked-JVM -javaagent integration tests
mvn verify

# Build and test the opt-in interactive demo module
mvn -Pdemo -pl examples/byterules-demo -am package

# Build and test the opt-in ByteRules Studio desktop companion
mvn -Pstudio -pl byterules-studio -am package
```

## Module Layout

- `byterules-bootstrap`: Minimal classes loaded on the Bootstrap ClassLoader.
- `byterules-agent`: Core agent, bundle loader, compilers, Byte Buddy runtime, and watcher.
- `byterules-studio`: Opt-in (`-Pstudio`) Swing + FlatLaf desktop companion for bundle exploration, rule authoring, dry-run testing, and live UDP audit viewing.
- `examples/byterules-demo`: Opt-in (`-Pdemo`) interactive web app and starter bundles.
- `schemas/bundle.schema.json`: JSON Schema Draft-07 for `bundle.toml`.

## Code & Architecture Conventions

1. **Java 8 Compatibility:** All modules target Java 8 (`source=8`, `target=8`, and `--release 8` on JDK 9+). Do not use APIs or syntax introduced in Java 9+.
2. **Zero-Dependency Bootstrap:** `byterules-bootstrap` must remain dependency-free and avoid `java.util.logging` or heavy allocations on hot dispatch paths.
3. **Logging in Agent:** Use `java.util.logging` (`JUL`) in `byterules-agent`; do not add SLF4J or Log4j dependencies.
4. **Shaded Relocations:** Any new runtime dependency in `byterules-agent` must be relocated under `io.byterules.shaded.*` in `byterules-agent/pom.xml` and verified by `ShadedAgentJavaAgentIT`.
5. **Control Flow:** Prefer explicit `if`/`else` blocks over ternary operators, and avoid `ThreadLocal` unless strictly required and safely bounded.

## Pull Request Checklist

- [ ] `mvn verify` passes (including `ShadedAgentJavaAgentIT`)
- [ ] `mvn -Pdemo -pl examples/byterules-demo -am package` passes
- [ ] `mvn -Pstudio -pl byterules-studio -am package` passes
- [ ] New behavior is covered by focused unit or integration tests
- [ ] Documentation (`README.md`, `CHANGELOG.md`, or `schemas/bundle.schema.json`) is updated if applicable

## Cutting a Release

ByteRules uses a tag-gated Draft GitHub Release workflow (`.github/workflows/release.yml`) so every release is verified and reviewed by a maintainer before going public:

1. **Verify versions and changelog:** Ensure `pom.xml` (and module parent `<version>` tags) match the target `<version>` (for example, `0.1.0`) and `CHANGELOG.md` has a finalized `## [<version>] - YYYY-MM-DD` section.
2. **Run full local verification:**
   ```bash
   mvn verify
   mvn -Pdemo -pl examples/byterules-demo -am package
   mvn -Pstudio -pl byterules-studio -am package
   ```
3. **Create and push an annotated tag** (or re-run `.github/workflows/release.yml` manually via `workflow_dispatch` for an existing `v*` tag):
   ```bash
   git tag -a v0.1.0 -m "ByteRules v0.1.0"
   git push origin v0.1.0
   ```
4. **Review and publish:** Open the generated **Draft Release** on GitHub, verify the attached JARs, `byterules-bundles-<version>.zip`, `SHA256SUMS.txt`, and extracted release notes, and then click **Publish release**.
