---
description: Review all committed and uncommitted changes on the current Git branch
---
Perform a thorough code review of all committed, staged, unstaged, and untracked changes on the current Git branch.

1. Batch `gitService.getBranchLog()`, `gitService.getBranchChangedFiles()`, and `gitService.getBranchDiff()` to inspect the full branch diff.
2. Audit the changes for:
   - **Correctness & Edge Cases:** Null handling, boundary conditions, resource cleanup, and error paths.
   - **Concurrency & Swing EDT Safety:** Thread-safety, EDT vs background execution, race conditions, and cancellation handling.
   - **Test Coverage:** Missing unit tests for new business logic, parsing, or state transitions.
   - **PMD, Spotless & Style Concerns:** Static analysis issues, naming consistency, and unnecessary complexity.
3. Report concrete findings with exact `path:line` citations and clear remediation guidance.

Additional focus: {{args}}
