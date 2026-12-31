---
description: Audit README, user manual, architecture docs, and regenerate manual screenshots
---
Audit the project documentation against recent codebase changes and identify any stale sections, missing features, or outdated screenshots.

1. Inspect recent changes using `gitService.getLog(15)` and `gitService.getBranchDiff()`.
2. Compare those changes against:
   - `README.md`
   - `docs/user_manual.md`
   - `docs/architecture.md`
   - `src/main/resources/docs/roxycode_user_guide.md`
3. Check `src/test/java/org/roxycode/app/ui/UserManualScreenshotGenerator.java` to determine whether any of the manual screenshots need updates or regeneration.
4. Summarize stale or missing documentation sections with exact `path:line` citations, and propose or apply updates when in the CODE phase.

Additional focus: {{args}}
