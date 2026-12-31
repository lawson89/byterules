---
description: Audit the codebase for dead code, duplication, oversized classes, and test hygiene
---
Audit the codebase across `src/main` and `src/test` (scoped to `{{args}}` if provided) for maintainability and cleanliness issues.

Focus on:
1. **Dead or Unused Code:** Unused classes, methods, fields, constants, or obsolete configuration/resources.
2. **Duplication:** Repeated logic or UI boilerplate that can be consolidated into existing or focused shared helpers.
3. **Utility & Library Reuse:** Custom re-implementations of functionality already provided by project utilities (such as `PathUtils`, `ConfigValueUtils`, `SwingHtmlUtils`, `UiComponents`, `FrontmatterUtils`) or bundled libraries (Apache Commons Lang/IO, Jackson, Flexmark).
4. **Oversized Classes & Methods:** Monolithic classes or overly long methods that would benefit from cohesive extraction.
5. **Test Hygiene:** Low-value trivial tests (getters/setters, reflection modifier checks, static prose assertions) or redundant test fixtures.
6. **Least Access:** Make sure all class members have the least access needed. It's ok for package or protected access if needed for unit tests.
7. **Javadoc:** All public methods need clear and concise javadoc

Return a prioritized list of concrete refactoring findings with exact `path:line` citations and brief, actionable recommendations.
