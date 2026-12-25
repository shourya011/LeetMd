# Project Engineering Instructions

> These instructions are binding for Claude Code (and any AI coding assistant) working on LeetMd.
> They exist to keep the codebase consistent with [ARCHITECTURE.md](ARCHITECTURE.md) and the
> decision records in [DECISIONS.md](DECISIONS.md). Humans working on the project should follow
> them too. When a rule here conflicts with a newer explicit instruction from the project owner,
> the owner wins — and update this file in the same change.

## 1. General Rules

- Follow the existing architecture as documented in ARCHITECTURE.md. Do not restructure packages
  or layers without an approved ADR update.
- Do not create unnecessary abstractions: no interfaces with a single implementation, no
  factories/strategies/DI frameworks unless a real second implementation exists or is planned
  in TASKS.md.
- Do not duplicate existing functionality: check `core`, `util`, and `persist` before writing a
  helper (e.g., hashing, JSON codec, atomic file writes already exist).
- Prefer simple, maintainable solutions. A solution a third-year student can read in one sitting
  beats a clever one.
- Never introduce dependencies without justification in the PR/plan and, for anything beyond the
  approved budget (TECH_STACK.md §12), without explicit approval (§9 below).
- Inspect existing code before modifying it. Read the file(s) end-to-end, find call sites, then
  change.
- Keep changes focused and reviewable: one concern per change; no drive-by refactors, no
  reformatting of untouched code.

## 2. Code Quality

- Use strict typing: Java with `-Xlint`-clean code; no `@SuppressWarnings` without a comment
  explaining why; no raw types; no unnecessary casts; avoid `null` — use `Optional` for
  absent-returning APIs and records/`Optional` fields only where genuinely optional.
- Avoid `any`-equivalent escape hatches: no `(Object)` casts around type systems, no unchecked
  map value grabs without validation.
- Write reusable and modular code, but only where reuse is demonstrated (rule of two).
- Keep functions focused and readable: target ≤ ~40 lines per method; extract steps with names
  that read as the domain does (`recordIntentBeforeSubmit`, not `doStep2`).
- Follow established naming conventions: types `UpperCamelCase`, methods/fields `lowerCamelCase`,
  packages `lowercase`, constants `UPPER_SNAKE_CASE`. Domain vocabulary is fixed by
  ARCHITECTURE.md (e.g., "manifest", "journal", "verdict", "run") — reuse those words.
- Handle errors explicitly: catch specific exception types, always attach context (problem slug,
  step, code), never empty `catch` blocks, never `printStackTrace` — use the logger.
- Avoid unnecessary complexity: no speculative generics, no deep inheritance (prefer
  composition), no clever one-liners that need decoding.
- Follow the project's formatting standards: **Spotless with google-java-format** is the
  authority. Run `mvn spotless:apply` before committing; never hand-debate formatting.

## 3. Architecture

- Follow ARCHITECTURE.md. If you believe it is wrong, stop and propose an ADR change (§9).
- Keep business logic separate from UI: classes under `core`, `run`, `automation`, `persist`
  must not import `javax.swing`/`java.awt` (except `RunEvent` marshalling glue in `ui`).
  UI classes must not contain parsing, validation, or selector logic.
- Use the established storage and browser automation layers:
  - All file access goes through `persist` (`SettingsStore`, `SubmissionJournal`,
    `AppDirectories`, `AtomicFiles`). Never scatter `Files.write` calls.
  - All browser interaction goes through `BrowserSession` / page objects / `SubmissionDriver`.
    Never instantiate Playwright outside `automation.session`.
- Validate external input at the boundary: `.md` content, settings files, and strings read from
  the page are untrusted. Parse/validate before use (PROJECT_BRIEF §8 rules are normative).
- Maintain clear separation of responsibilities per the component table in ARCHITECTURE.md §2.1.
- Respect the threading model (ARCHITECTURE.md §13): never block the Swing EDT — no disk,
  network, Playwright calls, or waits on the UI thread; marshal worker→UI updates through
  `SwingUtilities.invokeLater`; only the orchestrator worker thread may write the journal.
- Avoid unnecessary architectural changes: no new modules, no multi-module Maven build, no
  message buses, no Spring, no Docker.
- Document significant architectural decisions: new decision → new numbered ADR in
  DECISIONS.md with status `Proposed`; owner approves → `Accepted`; superseded decisions get
  `Superseded` with a pointer to the replacement.

**Project-specific architecture rules (non-negotiable):**

- **A1 — Journal before submit:** any code path that clicks Submit must first append and fsync
  an `INTENT_RECORDED` record (ARCHITECTURE.md §8.1). Never reorder or "optimize" this away.
- **A2 — AST-based sectioning:** the Markdown parser must split problem sections using the
  commonmark AST. Regex/line-based splitting of `^# ` is forbidden.
- **A3 — Selectors live in page objects:** selector strings must not appear in `run`, `ui`, or
  `persist`. When LeetCode changes its DOM, exactly one package should need edits.
- **A4 — Code read-back:** before submitting, editor content must be verified against the
  manifest (hash/equality). If verification fails, do not submit.
- **A5 — Single language:** Java only. No JS/Python helper scripts in the build. (Shell/batch
  files for packaging are allowed and reviewed case-by-case.)
- **A6 — No direct LeetCode HTTP:** the application process must not open sockets to leetcode
  (browser traffic only). No HTTP client dependencies for LeetCode.

## 4. Security

- Never expose secrets or credentials: no password fields, no credential parameters, no
  "temporary" cookie copying.
- Never collect LeetCode passwords. If a feature seems to need one, redesign the feature.
- Never transmit authentication cookies or session tokens: they must not leave the browser
  profile directory via application code (no uploads, no logs, no reports, no crash dumps).
- Keep sensitive browser session data local: the Playwright profile dir is the only session
  store; do not copy it, zip it, or include it in artifacts.
- Validate all external input (PROJECT_BRIEF §8 limits: 5 MB, UTF-8, problem-count caps).
- Follow applicable OWASP guidance for desktop apps: least privilege, safe file handling
  (owner-only permissions on POSIX), no implicit trust of file contents, dependency hygiene.
- Avoid insecure defaults: confirmation gates, rate limits, and dedupe default **on**; headless
  mode off; logging at INFO.
- Protect user data: reports/journals contain metadata only (slug, language, verdict, hashes) —
  never code bodies at INFO, never page contents, never profile data.
- Never bypass platform security protections: no CAPTCHA solvers, no stealth/anti-detection
  plugins, no user-agent spoofing, no attempts to defeat LeetCode bot checks. If automation is
  challenged, stop and hand control to the user (FR-23, ADR-018).
- Treat `.md` files as hostile input in tests: include cases with huge fences, pathological
  nesting, control characters, fake metadata attempting path traversal (`Problem URL:
  file:///etc/passwd`), and HTML-comment injection.

## 5. Testing

- Write tests for important business logic: parsing, validation, slug/language resolution,
  verdict mapping, dedupe, rate limiting, retry policy, journal recovery.
- Test Markdown parsing thoroughly: every error code and warning code in PROJECT_BRIEF §8.7
  needs at least one fixture; malformed-file cases are listed in TESTING.md §4.
- Test supported programming languages: the `LanguageRegistry` mapping table is covered by
  parameterized tests including every alias.
- Test critical user journeys: parse→preview→manifest; run state machine transitions
  (pause/resume/cancel); journal write-ahead and interrupted-run recovery — using fakes for
  the browser layer.
- Test browser automation with appropriate test fixtures: local HTML pages served over
  `com.sun.net.httpserver`. **Never contact leetcode.com from tests. Never use real
  credentials in tests — no exceptions.**
- Run lint and type checks: `mvn spotless:check` and `mvn -DskipTests compile` with warnings
  treated seriously (consider `-Werror` once the codebase is clean).
- Run relevant integration tests: `mvn test` must be green before any "done" claim; Phase 10
  adds the security suite and dependency audit.
- Run production build checks where appropriate: `mvn -q verify` and, for release work, the
  packaging smoke tests in DEPLOYMENT.md §8.
- Do not claim a feature works without verification: state what you ran and what it proved. If
  something was only reasoned about (e.g., a LeetCode selector never executed), say so and mark
  it for Phase 0/manual verification.

## 6. Development Workflow

Before implementing a feature:

1. Understand the requirement (read the relevant section of PROJECT_BRIEF.md).
2. Inspect the existing code (find the packages/classes it touches).
3. Identify affected files.
4. Identify dependencies and risks (especially: does it touch the journal invariant A1 or
   security rules §4?).
5. Create an implementation plan (ordered steps, tests to write).
6. Present the plan for approval.
7. Implement in small steps after approval (each step compiles and passes tests).
8. Run relevant tests (`mvn test`, plus targeted suites).
9. Review the changes (diff review against this file's rules).
10. Update documentation (see §8 — which docs must move with which changes).

## 7. Git

- Never overwrite unrelated changes: pull/rebase carefully; never `git checkout --` files you
  did not intend to discard.
- Never commit secrets: no `.env`, no cookie dumps, no profile directories, no real user
  journals. `.gitignore` must cover `logs/`, `*.jsonl` sample outputs, browser profiles.
- Use meaningful commit messages: Conventional-Commits style —
  `feat(parser): reject conflicting Language metadata`, `fix(driver): retry language dropdown
  once on stale element`, `docs: update ADR-012 delays`. Scope = package name.
- Review changes before committing: `git diff` reads the whole patch; ensure no debug prints,
  no leftover TODOs without tickets, no formatting churn.
- Avoid modifying unrelated files: if a change requires touching packaging and parser, say so
  in the plan.
- Do not force-push or rewrite shared history without approval (owner-only, ever).

## 8. Documentation

Keep documentation synchronized with implementation — docs are part of "done":

- Update **TASKS.md** when project progress changes (flip checkboxes, adjust status, mark
  blocked items honestly).
- Record significant decisions in **DECISIONS.md** (new ADR or status change; supersessions
  linked).
- Update **TESTING.md** when testing requirements change (new suites, changed fixtures,
  release checklist edits).
- Update **DEPLOYMENT.md** when deployment procedures change (new jpackage flags, CI changes,
  signing updates).
- Update **ARCHITECTURE.md** when components, flows, data schemas, or package layout change.
- Update **PROJECT_BRIEF.md** only for requirement-level changes (format spec, FRs, scope).
- Update **TECH_STACK.md** when a dependency is added/removed/upgraded materially.
- Keep cross-references valid: this file references sections by name; if you rename a section,
  fix references here too.

## 9. Approval Rules

- Ask before destructive operations (deleting user data dirs, dropping journal files, `git
  reset --hard`, overwriting reports).
- Ask before introducing significant dependencies (anything outside the approved budget:
  Playwright, commonmark-java, Jackson, FlatLaf, SLF4J/Logback, JUnit 5).
- Ask before changing architectural decisions (layer boundaries, storage format, automation
  approach, packaging approach) — via an ADR update.
- Never deploy without explicit approval (no "publish the release" without owner sign-off on
  the checklist in DEPLOYMENT.md §8).
- Never begin significant implementation before plan approval (§6 step 6).
- Report limitations and unresolved issues honestly: if a selector is unverified, if a test was
  skipped, if a platform build is untested — write it down (DECISIONS.md open questions or the
  PR description). Overclaiming is the worst failure mode of this project.

## 10. Project-Specific Rules (LeetMd additions)

- **Submission policy is sacred:** the app must never submit without the configured
  confirmation gate being satisfied in that run (FR-12). Any change to `confirmationMode`
  semantics needs an ADR.
- **Pause/cancel semantics:** never check `RunControl` *between* journal-intent and the submit
  click (ARCHITECTURE.md §8.3 note) — that window is atomic.
- **Language registry is the single source of truth:** parser aliases and LeetCode UI labels
  come from one table (`LanguageRegistry`). Adding a language = one table row + tests +
  PROJECT_BRIEF §8.3 update.
- **Verdict enum is closed:** map unknown UI text to `Unknown Error` and preserve the raw
  string in the journal — do not invent new verdicts in code without a PROJECT_BRIEF §7 change.
- **Phase discipline:** follow TASKS.md order. Do not start Phase 4 (browser) before Phases 2–3
  (parser/validation) are green; do not add UI polish (Phase 9) before the pipeline works
  end-to-end against fixtures.
- **Fixture-first for automation:** any new selector gets a fixture HTML page and a test before
  it is used in a real run path.
- **Honesty in status reporting:** every TASKS.md checkbox flipped must correspond to a green
  test or a documented manual verification (who/when/what).
- **Time and versions:** journal timestamps in UTC; release versions are semver `x.y.z` with
  numeric-only versions for jpackage (no `-SNAPSHOT` in released artifacts).
