---
description: Write focused JUnit 5 unit tests for a target class or recent changes
---
Design and write focused, high-value JUnit 5 unit tests for the target specified in `{{args}}` (or for `gitService.getChangedFiles()` if no target is specified).

1. Locate existing related tests using `symbolService.findRelatedTests(...)` and inspect their conventions (e.g., `TestWorkspaceFixture`, `@TempDir`, `SwingTestUtils`).
2. Focus exclusively on meaningful business logic, non-trivial algorithms, state transitions, parsing/serialization edge cases, and bug regressions (avoid trivial getter/setter, reflection, or static prose tests).
3. Cover happy paths, boundary/edge cases, and error paths concisely, preferring to extend existing test classes when appropriate.
4. Verify with `buildToolService.runRelatedTests()` and `buildToolService.buildAndTest()`.
