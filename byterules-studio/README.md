# ByteRules Studio

**ByteRules Studio** is an optional, standalone Swing + FlatLaf desktop companion for exploring/validating ByteRules rule bundles and viewing live loopback UDP audit events.

It is activated opt-in via the `-Pstudio` Maven profile so default `mvn test` and `mvn package` builds remain fast and free of UI or JSON dependencies.

## Building

```bash
mvn -Pstudio package
```

This produces a runnable shaded JAR at `byterules-studio/target/byterules-studio-0.1.0.jar`.

## Launching

```bash
java -jar byterules-studio/target/byterules-studio-0.1.0.jar [--bundles <path1,path2>] [--port <udpPort>]
```

Options:
- `--bundles <path1,path2>`: One or more bundle directories or `bundle.toml` files (repeatable).
- `--port <1..65535>`: Loopback UDP port to listen on (default: `41234`).
- `-h, --help`: Show CLI usage.

## Pairing with an Instrumented Application

Start your target JVM with the ByteRules agent and UDP audit sink enabled:

```bash
java -javaagent:byterules-agent/target/byterules-agent-0.1.0.jar=bundles=/path/to/bundles,auditUdpPort=41234,auditAppName=my-app -jar your-app.jar
```

ByteRules Studio binds strictly to `127.0.0.1` on the configured port and receives the non-blocking JSON v1 audit envelopes emitted by `UdpAuditSink`.

## Features

- **Light / Dark Theme**: Toggle between FlatLaf Light and Dark themes from the toolbar or `View` menu (persisted via `java.util.prefs.Preferences`). All open `RSyntaxTextArea` editor tabs synchronize live with `default.xml` / `dark.xml`.
- **Bundle Explorer**: Add/remove bundle root directories, toggle **Test Mode**, browse bundles and rules in a tree, inspect structured `BundleMetadata`, `RuleDefinition`, and `TargetMatcherSpec` details alongside source previews, double-click or right-click (**Edit in Authoring** / **Test Rule...**), and run asynchronous bundle and rule compilation checks.
- **Scaffolding Wizards**:
  - **New Bundle...**: Creates a schema-valid `bundle.toml` (`SECURITY`/`TEST` mode, `BLOCK`/`AUDIT`/`INJECT` action), `handlers/`, `scripts/`, and an optional starter rule with path-traversal and overwrite protection.
  - **New Rule...**: Appends a new `[[rules]]` entry to a loaded bundle and generates starter `handlers/<ClassName>.java` (`AbstractRuleHandler` with Janino explicit-cast notes), `scripts/<ruleId>.jexl`, or inline `expr`.
- **Rule Authoring Workbench**: Multi-tab `RSyntaxTextArea` editor with syntax highlighting (`.java`, `.jexl`, `.toml`), line numbers, Java code folding, bracket matching, undo/redo, dirty `*` indicators, unsaved-changes prompts on tab close/exit, collapsible Find bar (`Ctrl/Cmd+F`), Save (`Ctrl/Cmd+S`), Save All, Revert, and a bottom **Problems** table with click-to-jump diagnostics for TOML, Janino, and JEXL errors. Saving files validates in Studio without auto-touching `.reload`, keeping multi-file edits atomic.
- **Trigger Reload (`.reload`)**: Use the **Trigger Reload** toolbar button or `File -> Trigger Reload` (`Ctrl/Cmd+Shift+R`) to touch `.reload` in each configured bundle root (or the parent directory when a root points directly to `bundle.toml`), signaling running ByteRules agents with `reload=watch` to reload atomically.
- **Dry-Run Rule Tester**: Compile and invoke any rule in-process against synthetic arguments (`STRING`, `INT`, `LONG`, `DOUBLE`, `BOOLEAN`, `NULL`, `JSON`), return values, `RuleContext` user, and attributes with isolated `AuditEvent` capture, background timeout protection (5 s), and structured `ALLOWED` / `BLOCKED` / `RETURN_OVERRIDDEN` / error output.
- **Live Audit Viewer**: Listen on `127.0.0.1:<port>`, filter live events by `Action`, `App / PID`, or free-text search, pause/resume with bounded buffering, auto-scroll a 10,000-event ring-buffer table, inspect full event fields (with `[TRUNCATED]` indicator and **Copy JSON**), and export filtered events to **CSV** or **JSONL**.
