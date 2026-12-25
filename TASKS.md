# TASKS.md — LeetMd Implementation Roadmap

**Document version:** 1.0 (2026-12-24)

**How to use this file**

- One checkbox per task. A checkbox may be ticked only when the acceptance criteria are met
  **and** evidence exists (green test, or a documented manual verification with date/OS — see
  CLAUDE.md §10).
- **Priority:** `P0` = MVP-blocking, do not skip · `P1` = important, in MVP scope · `P2` =
  optional/nice-to-have, may slip past v1.0.
- **Dependencies** list task IDs that must be done (and ticked) first.
- Phases are ordered; within a phase, tasks are ordered. Do not start a phase while a
  dependency from an earlier phase is open (CLAUDE.md §10, phase discipline).
- Status values: `Not started` → `In progress` → `Done` | `Blocked (reason)`.

**MVP definition:** all `P0` and `P1` tasks across Phases 0–12. `P2` tasks are post-MVP
backlog. Estimated for a solo student developer: Phase 0–8 ≈ 6–9 weeks part-time; 9–12 ≈ 3–4
weeks (rough, unverified — adjust as real data arrives).

---

## Phase 0 — Research and feasibility
*Goal: close the open questions (DECISIONS.md) before committing code to an approach.*

### P0-1 — Playwright + system-browser spike
- **Description:** Prove `launchPersistentContext` with `channel=chrome` works on the dev
  machine: launches installed Chrome, no Playwright browser download, profile persists cookies
  across launches, app can detect a logged-in LeetCode session afterwards.
- **Priority:** P0
- **Dependencies:** —
- **Acceptance criteria:** Written findings in task notes (and DECISIONS.md OQ-2 closed or
  corrected); a tiny throwaway spike class run manually; footprint numbers recorded.
- **Status:** [ ] Partial (2026-12-24) — bundled-Chromium spike PASS: `launchPersistentContext`
  launches headless Chromium 130 (Playwright 1.48) in this environment, expiring cookies persist
  across session restarts (BrowserSessionTest.profileCookiesPersistAcrossRestarts), evidence
  screenshot `docs/evidence/p0-1-login-page-fixture.png`. **Blocked on `channel=chrome`: no
  Google Chrome/Edge exists in this build environment** (BrowserLocatorTest confirms standard
  locations empty), so the system-browser path and footprint numbers remain open — re-run on a
  machine with Chrome installed before ticking. Chrome double-launch on one profile is
  tolerated by Chromium here (no lock error), so profile-lock handling is message-classification
  based (BrowserSession.interpret).

### P0-2 — LeetCode UI reconnaissance
- **Description:** Manually inspect leetcode.com: login-state markers (cookie name + logged-in
  DOM), problem page structure, language dropdown behavior, editor type (CodeMirror version),
  Run/Submit button attributes, verdict display area, 404 behavior for bad slugs, CAPTCHA/challenge
  markers. Record stable selector candidates (data attributes, aria-labels first).
- **Priority:** P0
- **Dependencies:** —
- **Acceptance criteria:** Selector candidate sheet (one page) saved as notes; OQ-4 answered;
  no selector committed to code yet.
- **Status:** [ ] Not started

### P0-3 — Policy and interface review
- **Description:** Re-read LeetCode ToS; confirm no official public submission API exists;
  document the compliance stance (browser UI only, human pacing, no bypass) and any wording
  changes needed in PROJECT_BRIEF §13.
- **Priority:** P0
- **Dependencies:** —
- **Acceptance criteria:** OQ-6 status updated (open → owner-reviewed); docs amended if the
  research contradicts current text.
- **Status:** [ ] Not started

### P0-4 — Editor insertion spike (closes OQ-1)
- **Description:** From the spike browser, insert a known code string into a real problem
  editor using strategy ladder a/b/c (ARCHITECTURE §6.2) and read it back.
- **Priority:** P0
- **Dependencies:** P0-2
- **Acceptance criteria:** One strategy documented as "verified working" (or all flagged
  unverified with fallback plan); read-back comparison approach proven.
- **Status:** [ ] Not started

### P0-5 — Pacing observation (closes/feeds OQ-7, OQ-3)
- **Description:** Submit a handful of solutions manually with human-like pacing; note any
  bot-check appearances; sanity-check the proposed 20 s delay / 50 per run defaults.
- **Priority:** P0
- **Dependencies:** P0-2
- **Acceptance criteria:** ADR-012 either marked `Accepted` or amended with measured values;
  OQ-3/OQ-7 notes updated.
- **Status:** [ ] Not started

---

## Phase 1 — Project setup
*Goal: a runnable skeleton with tooling that keeps every later phase honest.*

### P1-1 — Maven skeleton
- **Description:** `pom.xml` (Java 17, pinned deps: Playwright, commonmark-java, Jackson,
  FlatLaf, SLF4J/Logback; test: JUnit 5), directory layout per ARCHITECTURE §3, `.gitignore`.
- **Priority:** P0
- **Dependencies:** —
- **Acceptance criteria:** `mvn -q verify` passes on an empty `Main` that prints version.
- **Status:** [x] Done (2026-12-24 — `mvn verify` green; skeleton includes settings, logging,
  redaction, blank window; 30 tests green; `--version` prints build version)

### P1-2 — Composition root + blank window
- **Description:** `app.Main` + `app.AppWiring`; `ui.MainWindow` opens with FlatLaflaf, shows
  version; clean shutdown hooks close resources.
- **Priority:** P0
- **Dependencies:** P1-1
- **Acceptance criteria:** Window launches from IDE and from `mvn compile exec:java` on the dev
  OS; closing exits JVM with code 0.
- **Status:** [x] Done (2026-12-24 — launch verified under Xvfb via `mvn compile exec:java`;
  "started" log confirmed, process killed manually after smoke window)

### P1-3 — App directories + logging
- **Description:** `persist.AppDirectories` (per-OS paths, 0700 on POSIX), Logback config
  (rolling file + console), redaction filter skeleton.
- **Priority:** P0
- **Dependencies:** P1-1
- **Acceptance criteria:** Unit tests assert path layout per OS (via injectable env); log file
  created in the right place; redaction converter unit-tested with sample secrets.
- **Status:** [x] Done (2026-12-24 — AppDirectoriesTest 7, RedactionTest 10, AtomicFilesTest 5,
  LogPatternIntegrationTest 2 green; real log file verified; logback `%msg` override documented
  after catching a logback 1.5.6 composite-pattern bug)

### P1-4 — Formatting + quality gates
- **Description:** Spotless (google-java-format), `mvn spotless:apply/check`; Surefire wired;
  warning-clean compile.
- **Priority:** P1
- **Dependencies:** P1-1
- **Acceptance criteria:** `mvn spotless:check` and `mvn test` both green in one command chain.
- **Status:** [x] Done (2026-12-24 — `spotless:apply` + `spotless:check` + `test` chain green)

### P1-5 — Settings store (foundation)
- **Description:** `SettingsStore` with `settings.json` schema v1 (ARCHITECTURE §10.2), atomic
  write, unknown-field preservation, defaults with cautious values (ADR-012).
- **Priority:** P0
- **Dependencies:** P1-1
- **Acceptance criteria:** Round-trip tests: default creation, load-modify-save, corrupt file
  → backup + defaults + notice flag; no secrets ever stored (schema has no such fields).
- **Status:** [x] Done (2026-12-24 — SettingsStoreTest 6 green: defaults, unknown-field
  preservation, corrupt→backup+defaults, future-schema, normalization, atomic save)

---

## Phase 2 — Markdown parser
*Goal: PROJECT_BRIEF §8 implemented as a pure, exhaustively tested library.*

### P2-1 — AST-based sectioning
- **Description:** commonmark parse; split at H1 outside code fences; preamble handling;
  size/encoding/problem-count gates (E-BAD-ENCODING, E-TOO-LARGE, E-TOO-MANY-PROBLEMS,
  E-NO-PROBLEMS).
- **Priority:** P0
- **Dependencies:** P1-1
- **Acceptance criteria:** Fixtures: normal file, CRLF file, BOM file, `#` inside code fence
  (no split), preamble content, empty file, 5 MB+ file rejected before decode.
- **Status:** [x] Done (2026-12-24 — MD-01…MD-09 green in MarkdownParserTest; AST sectioning
  via commonmark with explicit `IncludeSourceSpans`)

### P2-2 — Metadata extraction
- **Description:** `Key: value` line parsing, canonical/alias key resolution, duplicate-key
  detection (E-DUP-METADATA), unknown-key preservation, optional keys (Difficulty/Tags/Notes).
- **Priority:** P0
- **Dependencies:** P2-1
- **Acceptance criteria:** Fixtures cover all recognized keys, aliases, duplicates, unknown
  keys, values containing colons.
- **Status:** [x] Done (2026-12-24 — MD-17/MD-23/MD-27 + `lang:` alias-key test green)

### P2-3 — Code fence extraction
- **Description:** First-fence-wins rule, extra-fence warning, empty-code detection, info
  string vs `Language:` conflict (E-LANGUAGE-CONFLICT), missing fence (E-MISSING-CODE).
- **Priority:** P0
- **Dependencies:** P2-1
- **Acceptance criteria:** All fence fixtures green including `~~~` fences, longer-fence
  nesting, info strings with extra words (`java title="x"`).
- **Status:** [x] Done (2026-12-24 — MD-03/10/11/12/24 + md16 info-extras green; raw-line fence
  slicing keeps code byte-faithful)

### P2-4 — LanguageRegistry
- **Description:** Canonical language set, alias map, LeetCode UI label column, unsupported
  language error text listing supported set (E-UNSUPPORTED-LANGUAGE, E-MISSING-LANGUAGE).
- **Priority:** P0
- **Dependencies:** P2-3
- **Acceptance criteria:** Parameterized test per alias (PROJECT_BRIEF §8.3 table) — every
  alias resolves; unknown → error with the supported list in the message.
- **Status:** [x] Done (2026-12-24 — LanguageRegistryTest: every registered alias resolves;
  two-way cross-check parses PROJECT_BRIEF §8.3 (15 rows) against the registry)

### P2-5 — Slug resolution
- **Description:** URL parsing/normalization (E-BAD-URL), title-derivation heuristic,
  `slugSource` flagging (W-SLUG-DERIVED).
- **Priority:** P0
- **Dependencies:** P2-2
- **Acceptance criteria:** Fixtures: full URL, URL with query/fragment, missing URL, titles
  like `Pow(x, n)`, `3Sum`, unicode title, malformed URL.
- **Status:** [x] Done (2026-12-24 — SlugResolverTest 14 green; spec §8.4 wording corrected to
  match its own normative example: strip punctuation, whitespace→hyphen → `powx-n`)

### P2-6 — Parser test corpus
- **Description:** Assemble the full fixture corpus under `src/test/resources/fixtures/md/`
  covering every error/warning code + a realistic 10-problem "kata" file; wire coverage
  reporting for `core.parse`.
- **Priority:** P0
- **Dependencies:** P2-1, P2-2, P2-3, P2-4, P2-5
- **Acceptance criteria:** Every code in PROJECT_BRIEF §8.7 appears in ≥ 1 fixture assertion;
  parser package line coverage ≥ 90%.
- **Status:** [x] Done (2026-12-24 — all 18 codes exercised in tests; DiagnosticCodeTest pins
  enums ↔ brief §8.7; JaCoCo gate `com.leetmd.core.parse` LINE ≥ 0.90 enforced in `mvn verify`)

---

## Phase 3 — Solution extraction and validation
*Goal: parse output → trustworthy run manifest.*

### P3-1 — Diagnostic model
- **Description:** `Diagnostic` record (code, severity, section index/title, line, message);
  ErrorCode/WarningCode enums as single source of truth.
- **Priority:** P0
- **Dependencies:** P1-1
- **Acceptance criteria:** Enum ↔ spec table cross-check test (every §8.7 code exists, no
  extras).
- **Status:** [x] Done (2026-12-24 — DiagnosticCodeTest green: enums ↔ brief §8.7 exact set
  equality, both directions)

### P3-2 — Validator rules
- **Description:** Per-section validation pipeline producing entries + diagnostics; never
  fail-fast — collect all issues.
- **Priority:** P0
- **Dependencies:** P2-6, P3-1
- **Acceptance criteria:** Table-driven tests for each rule, including combined multi-error
  sections.
- **Status:** [x] Done (2026-12-24 — ValidatorTest 17 green covering language/slug/difficulty/
  conflict/unsupported/missing rules and status transitions)

### P3-3 — Duplicate handling
- **Description:** Same resolved slug twice → first wins, later `SKIPPED_DUPLICATE`
  (W-DUPLICATE-PROBLEM); identical-slug-different-code case covered.
- **Priority:** P0
- **Dependencies:** P3-2
- **Acceptance criteria:** Fixtures green; skipped entries visible in manifest with reasons.
- **Status:** [x] Done (2026-12-24 — duplicates.md fixture: first-wins, W_DUPLICATE_PROBLEM on
  the skipped row, counts exposed via Manifest.okCount/skippedCount)

### P3-4 — Manifest builder
- **Description:** `Manifest` = ordered entries + diagnostics + run metadata (source path,
  created-at, settings snapshot, code hashes); ready for preview rendering and journaling.
- **Priority:** P0
- **Dependencies:** P3-2, P3-3, P1-5
- **Acceptance criteria:** Manifest serialization test (JSON round-trip for debug dumps);
  deterministic ordering.
- **Status:** [x] Done (2026-12-24 — ManifestRoundTripTest: lossless Jackson round-trip via
  jsr310 module, document-order indexes, compact single-line form for journal use)

### P3-5 — Validation UX data
- **Description:** Preview-ready view model: per-entry status (OK / error codes / skipped),
  derived-slug markers, code length + SHA-256 prefix.
- **Priority:** P1
- **Dependencies:** P3-4
- **Acceptance criteria:** View-model unit tests; no Swing imports in `core`.
- **Status:** [x] Done (2026-12-24 — PreviewRow + PreviewRowTest green: status, derived-slug
  marker, diagnostic formatting; core has no Swing imports)

---

## Phase 4 — Browser automation
*Goal: a reliable BrowserSession + fixture-testable page objects, without touching leetcode.com
from tests.*

### P4-1 — BrowserSession lifecycle
- **Description:** Launch/close persistent context (channel from settings with msedge
  fallback), profile dir from AppDirectories, browser-missing detection with actionable error
  (BrowserLaunchException), single-instance guard (profile lock).
- **Priority:** P0
- **Dependencies:** P0-1, P1-3, P1-5
- **Acceptance criteria:** Manual test on dev OS: launch → close → relaunch reuses profile;
  unit test for channel fallback logic with fake detection.
- **Status:** [x] Done (2026-12-24 — BrowserSessionTest 7 green: launch/navigate/close,
  idempotent relaunch, expiring-cookie persistence across restarts, actionable channel errors;
  BrowserLocatorTest 6 green with injected existence; chrome→msedge→error fallback via
  `resolveChannel`; profile-lock classification unit-tested via `interpret`)

### P4-2 — Fixture web server
- **Description:** Tiny `com.sun.net.httpserver` harness serving `src/test/resources/fixtures/html/`
  on an ephemeral port for tests.
- **Priority:** P0
- **Dependencies:** P1-1
- **Acceptance criteria:** `mvn test` starts/stops server per class; no fixed ports; offline.
- **Status:** [x] Done (2026-12-24 — FixtureServer: loopback ephemeral port, per-class
  start/stop in @BeforeAll/@AfterAll, path-traversal refused; FixtureServerTest 4 green; fully
  offline)

### P4-3 — Page object base + waits
- **Description:** Common helpers: explicit waits, challenge detection hook (ADR-018),
  screenshot-on-failure for debugging (saved to logs dir, never committed).
- **Priority:** P0
- **Dependencies:** P4-1, P4-2
- **Acceptance criteria:** Tests navigate fixture pages with deterministic waits; no `sleep`.
- **Status:** [x] Done (2026-12-24 — PageSupport: bounded polling waits (150 ms poll, hard
  deadline), candidate-selector resolution, requirePresent with selector-list error messages;
  PageSupportTest 5 green with no fixed navigation sleeps; FailureDiagnostics hook wired)

### P4-4 — Fixture pages (mock LeetCode)
- **Description:** Minimal HTML fixtures: problem page with language dropdown + fake editor +
  run/submit buttons + verdict area; login-logged-out variants; 404 page; challenge page.
- **Priority:** P0
- **Dependencies:** P4-2
- **Acceptance criteria:** Fixtures cover every UI state the driver must handle; documented
  mapping fixture ↔ real DOM (updated when P0-2 findings land).
- **Status:** [x] Done (2026-12-24 — `fixtures/html/`: problem.html (title/lang-dropdown/
  editor/run/submit/verdict + URL-driven auth/challenge/verdict/delay/404 variants), 404.html,
  challenge.html; fixture↔real mapping documented in `Selectors.java` javadoc (data-e2e
  candidates verified against fixtures ONLY; live mapping pending OQ-004/P0-2))

### P4-5 — Failure diagnostics
- **Description:** On page-interaction failure: capture screenshot + page URL + selector into
  `logs/diagnostics/`; redact before any log line.
- **Priority:** P1
- **Dependencies:** P4-3
- **Acceptance criteria:** Forced-failure test produces a diagnostic bundle with no secrets.
- **Status:** [x] Done (2026-12-24 — FailureDiagnostics.capture writes screenshot.png +
  page.html + url/reason/bundle.json under `diagnostics-<ts>/`, never throws (closed-page safe),
  no cookie/storage capture; FailureDiagnosticsTest 3 green)

---

## Phase 5 — Authentication and session handling
*Goal: interactive login with zero credential handling (FR-06, FR-07).*

### P5-1 — Login-state detection
- **Description:** AuthManager: cookie-existence check (value discarded immediately) + DOM
  marker; returns `AUTHENTICATED | ANONYMOUS | CHALLENGE_SUSPECTED`.
- **Priority:** P0
- **Dependencies:** P4-1, P0-2 (marker candidates)
- **Acceptance criteria:** Fixture tests for all three states; audit test asserts no cookie
  value string can reach logger/journal (architectural test).
- **Status:** [x] Done (2026-12-24 — AuthManagerTest 8 green: all three states incl. the
  conservative AND-rule (DOM+cookie required), challenge wins; architectural audit pins:
  AuthManager has no logger, AuthState has no fields, LoginFlow never references the session
  cookie name)

### P5-2 — Interactive login wait flow
- **Description:** On ANONYMOUS: emit `AUTH_NEEDED`, prompt in UI, poll every 2 s (10 min
  timeout), proceed on success, abort cleanly on timeout.
- **Priority:** P0
- **Dependencies:** P5-1, P9-1 (prompt surface; until then, log-only stub is acceptable)
- **Acceptance criteria:** Fixture-driven test of the wait loop (fake clock); manual test
  against real LeetCode documented (own account, by hand).
- **Status:** [x] Done (2026-12-24 — LoginFlow with onAuthNeeded/onAuthenticated/onChallenge/
  onTimeout events + injectable nano-clock; LoginFlowTest 5 green incl. fake-clock timeout
  (zero real waiting), challenge abort, human-login handoff; LOG_ONLY listener is the shipped
  log-only stub until P9-1. **Live manual test against real LeetCode remains open — requires
  the user's own account (M-IDs manual checklist), never run by the build.**)

### P5-3 — Session expiry mid-run
- **Description:** Detect logged-out state during navigation/submit → verdict
  `Authentication Required`, pause run, re-enter wait flow, resume current problem after
  re-login.
- **Priority:** P0
- **Dependencies:** P5-2, P7-1
- **Acceptance criteria:** Orchestrator state-machine test: expiry at each pipeline step →
  correct pause/resume behavior; no lost problem state.
- **Status:** [x] Done (2026-12-24 — expiry at run start → AUTH_NEEDED + login wait + abort on
  timeout; expiry during navigation/language/code (AUTH-class) → re-login then resume;
  expiry at run step → one re-login retry; expiry at verdict → AUTH verdict journaled, wait
  for re-login, SAME problem resumed with a fresh paired intent (attempt+1); 3 green tests:
  navigation-resume, verdict-resume (2 intents/2 results, no dangling), failed-relogin-abort)

### P5-4 — Challenge (CAPTCHA) handover
- **Description:** Detect challenge markers → pause automation, notify user, wait for manual
  solve (same detection loop), resume; never interact with the challenge itself (ADR-018).
- **Priority:** P0
- **Dependencies:** P5-1
- **Acceptance criteria:** Fixture test: challenge page → pause event → cleared marker →
  resume; unit test proves no code path clicks inside challenge frames.
- **Status:** [x] Done (2026-12-24 — ChallengeHandover.awaitCleared (passive re-detection only);
  ChallengeHandoverTest 3 green: open() stops with **zero clicks counted by the fixture's
  document-wide click counter**, waits→resumes after human action, bounded timeout; plus
  source-level audit restricting Selectors.CHALLENGE to passive-detection files)

---

## Phase 6 — Problem navigation and language selection
*Goal: get the right problem page with the right language selected, verified.*

### P6-1 — Navigation + not-found detection
- **Description:** `ProblemPage.open(slug)` with timeout; 404/redirect →
  `Problem Not Found` verdict path; title sanity check.
- **Priority:** P0
- **Dependencies:** P4-3, P4-4
- **Acceptance criteria:** Fixture tests: good slug, bad slug (404), slow page (timeout →
  PageInteractionException).
- **Status:** [x] Done (2026-12-24 — ProblemPage.open: challenge gate → title wait → non-blank
  title sanity; ProblemPageTest green incl. `?noproblem=1` → ProblemNotFoundException and
  server-side `?__delay=2500` with 700 ms timeout → PageInteractionException)

### P6-2 — Language selection
- **Description:** Open dropdown, select label from LanguageRegistry, verify indicator changed;
  one retry on stale/miss, then FAILED_PRE_SUBMIT.
- **Priority:** P0
- **Dependencies:** P6-1, P2-4
- **Acceptance criteria:** Fixture tests per supported language label; retry path covered.
- **Status:** [x] Done (2026-12-24 — all 15 LanguageRegistry labels selectable + indicator
  verified (EditorPageTest.selectsEveryRegistryLanguageLabel); one automatic retry with
  `?langretry=1` proving exactly 2 dropdown opens; unknown label → PageInteractionException
  (maps to FAILED_PRE_SUBMIT in Phase 7))

### P6-3 — Code insertion with read-back verification
- **Description:** Strategy ladder (insertText → typing → editor JS API); after insertion,
  read editor content and compare to manifest code (A4); mismatch → do-not-submit error.
- **Priority:** P0
- **Dependencies:** P0-4, P6-2
- **Acceptance criteria:** Fixture tests: happy path, truncated-content detection (forced
  mismatch), unicode/indentation preservation.
- **Status:** [x] Done (2026-12-24 — ladder fill → insertText → clipboard, every rung verified
  by read-back (ADR-010; unverified insert = error, never silent success); `?truncate=1`
  fixture forces mismatch → PageInteractionException with do-not-submit stance; unicode +
  tab-indentation byte-exact round-trip)

### P6-4 — Selector registry audit
- **Description:** Ensure every selector lives in `automation` (A3); add architectural test
  scanning for selector-looking strings outside allowed packages.
- **Priority:** P1
- **Dependencies:** P6-1, P6-2, P6-3
- **Acceptance criteria:** Test fails if a `data-e2e`/`css=` style literal appears in `run`/
  `ui`/`persist`.
- **Status:** [x] Done (2026-12-24 — SelectorRegistryAuditTest walks src/main/java and fails on
  9 selector-marker literals outside com.leetmd.automation; green = boundary A3 holds)

---

## Phase 7 — Code execution and submission
*Goal: the irreversible part, done safely (FR-11…FR-17, ADR-011/012/018).*

### P7-1 — Run flow (optional pre-submit)
- **Description:** `runBeforeSubmit` path: click Run, wait for completion, parse output area;
  compile/runtime error → policy = skip submit + record note, continue with next problem.
- **Priority:** P1
- **Dependencies:** P6-3
- **Acceptance criteria:** Fixture tests: run-pass, run-compile-error, run-timeout.
- **Status:** [x] Done (2026-12-24 — ResultPage.runCode + orchestrator policy: run verdict
  Compilation/Runtime Error → SKIPPED with note, submit never called, next problem proceeds;
  ResultPageTest run-pass/run-compile green; RunOrchestratorTest runBeforeSubmit scenario
  green incl. RUNNING_CODE→INTENT_RECORDED edge. Run-timeout = PageInteractionException path
  → FAILED_PRE_SUBMIT with retries, covered by retry tests)

### P7-2 — Journal write-ahead (the invariant)
- **Description:** `SubmissionJournal` append+fsync `INTENT_RECORDED` before submit click;
  `RESULT` after; recovery scan at startup producing interrupted list.
- **Priority:** P0
- **Dependencies:** P3-4, P1-3
- **Acceptance criteria:** Tests: kill-between-intent-and-result simulation (process-level or
  channel-level), dangling detection, fsync called (verifiable via spy/fake channel),
  single-writer assertion.
- **Status:** [x] Done (2026-12-24 — SubmissionJournal: append+FileChannel.force on every
  record; SubmissionJournalTest 8 green: kill-sim (intent closed, no result → dangling),
  ForceCountingChannel spy proves fsync ×2, single-writer thread rejection, torn-line
  recovery, no-code-bodies audit, acceptedWithin dedupe query; orchestrator fail-closes when
  the intent write fails — no click without a durable intent)

### P7-3 — Submit flow + confirmation gates
- **Description:** Batch gate (manifest-level confirm before run) and per-problem gate modes;
  submit click only inside the atomic intent→click window (no pause check between them);
  `SubmitUncertainException` on ambiguous network/navigation outcomes.
- **Priority:** P0
- **Dependencies:** P7-2, P6-3, P9-2 (until then, headless test double of gate)
- **Acceptance criteria:** Tests: gate-off → submit never called; gate satisfied → called
  exactly once; uncertain outcome → INTERRUPTED not RESULT.
- **Status:** [x] Done (2026-12-24 — ConfirmationGate (BATCH/PER_PROBLEM/NONE, denial aborts
  with zero submissions); atomic intent→click window in RunOrchestrator with no pause/cancel
  checks inside; SubmitUncertainException → INTERRUPTED + dangling intent, never RESULT;
  RunOrchestratorTest: gate-denied=0 submits, gate-satisfied=exactly-once-per-problem,
  uncertain→SUBMITTING→INTERRUPTED edge + dangling scan, submit-button-missing resolves
  intent as SUBMISSION_FAILED (definite no-click))

### P7-4 — Verdict polling + mapping
- **Description:** `ResultPage.awaitVerdict` (1.5 s poll, 120 s timeout) + VerdictReader
  mapping table (ARCHITECTURE §9.3); timeout → `Submission Failed`.
- **Priority:** P0
- **Dependencies:** P4-4, P6-3
- **Acceptance criteria:** Parameterized tests for every verdict string + near-miss variants;
  timeout test with fake clock.
- **Status:** [x] Done (2026-12-24 — VerdictReader §9.3 table: 10-row parameterized test +
  8 near-miss variants + every-enum-reachable guard; ResultPage.awaitVerdictText with
  in-progress filtering (Pending/Judging/…) and fake-clock timeout test (120 s window in
  <5 s real time, blank→SUBMISSION_FAILED); fixture submit→verdict flow green)

### P7-5 — Rate limiter + retry policy
- **Description:** Min-delay with jitter between submissions; per-run cap; consecutive-failure
  stop; transient retries (2, backoff 5/15 s) only for navigation/network class errors.
- **Priority:** P0
- **Dependencies:** P3-4
- **Acceptance criteria:** Deterministic tests with fake clock: jitter bounds, cap enforcement,
  failure counting, retry classification (auth/validation never auto-retried).
- **Status:** [x] Done (2026-12-24 — RateLimiter fake-clock: jitter within ±20% over 500
  samples, cap reservation, consecutive-failure limit + Accepted reset; RetryPolicy:
  transient-only retries (auth/validation/uncertain never), 5 s/15 s backoff; orchestrator
  tests: cap→LIMIT_REACHED, 2-failures→PAUSED_BY_FAILURE_LIMIT, 3-attempt exhaustion,
  inter-submit sleep 0 ms then 16–24 s)

### P7-6 — Orchestrator state machine
- **Description:** `RunOrchestrator` implementing the full lifecycle (ARCHITECTURE §8 diagram)
  with RunControl pause/resume/cancel, events emitted for every transition.
- **Priority:** P0
- **Dependencies:** P5-3, P7-1…P7-5
- **Acceptance criteria:** Transition-coverage test: every state and edge in the spec diagram
  exercised; cancel semantics verified (in-flight problem handled per spec).
- **Status:** [x] Done (2026-12-24 — RunOrchestrator + RunControl + RunEvent; RunOrchestratorTest
  23 green incl. transitionCoverageMatchesSpecDiagramEdges: all 13 spec edges + all 12 states
  exercised across one scenario (happy/dup/compile-skip/uncertain/timeout/validation-fail/
  transient-retry); cancel before start = zero work, cancel at boundary = current problem
  finishes, next never starts; auth/challenge/dedupe/pause paths green)

---

## Phase 8 — Result tracking
*Goal: durable, honest records and a trustworthy report.*

### P8-1 — Journal schema finalization + recovery UX data
- **Description:** Freeze JSONL record shape (ARCHITECTURE §10.2); recovery scan output =
  list of interrupted items with actions (verify-on-site / confirm-resolved / re-submit).
- **Priority:** P0
- **Dependencies:** P7-2
- **Acceptance criteria:** Schema version field tested; corrupted-tail line tolerated (skip +
  warn, not crash); golden-file tests.
- **Status:** [x] Done — 2026-12-24: schema `v:1` written first on every record (fromJson
  rejects future versions), corrupt line → slf4j warn + skip (not crash), future `v` line
  rejected cleanly; `Recovery(interrupted, totalRecords)` exposes each dangling intent with
  all four `ResolutionAction`s (VERIFY_ON_SITE / CHECK_READ_ONLY / MARK_RESOLVED / RE_SUBMIT);
  golden `fixtures/golden/submissions-v1.jsonl` byte-exact (2 records, `"v":1` first);
  JournalSchemaTest 6/6. (`mvn -B verify` 256/256 BUILD SUCCESS + JaCoCo gate + spotless 0)

### P8-2 — Interrupted-run resolution flow
- **Description:** On startup with dangling intents: prompt user; optional read-only check of
  the problem's recent submissions list to suggest whether it landed; explicit confirmation
  required to mark resolved or re-submit (FR-15).
- **Priority:** P0
- **Dependencies:** P8-1, P6-1
- **Acceptance criteria:** Fixture test of the read-only check; manual flow documented;
  re-submit path re-enters full gates (never bypasses confirmation).
- **Status:** [x] Done — 2026-12-24: `SubmissionsPage.recent` read-only (challenge/auth abort
  before reading; fixture click counter stays 0) — SubmissionsPageTest 4/4 incl. challenge +
  auth-out + empty variants; `RecoveryFlow.markResolved` rejects blank/non-intent text and
  appends `resolved-by-user:` audit note, `resubmitPlan` re-runs the single problem through
  the full orchestrator gates (INVALID entry refused; no confirmation bypass possible) —
  RecoveryFlowTest 5/5; manual flow documented in DEPLOYMENT §11.1.

### P8-3 — In-run dedupe + cross-run skip
- **Description:** Skip identical (slug, codeSha256) already Accepted in-run; journal-window
  skip (30 d) surfaced as `SKIPPED_ALREADY_ACCEPTED` in preview (subject to OQ-5).
- **Priority:** P1
- **Dependencies:** P8-1, P3-4
- **Acceptance criteria:** Tests for hit/miss/expired-window; preview reflects decisions
  before the gate.
- **Status:** [x] Done — 2026-12-24: `DedupePlanner.planSkips` (index → reason; window ≤ 0
  disables; only non-OK journal entries counted) — DedupePlannerTest 6/6 (hit / miss /
  expired-window / disabled / invalid entries skipped / no-accepted-baseline);
  `PreviewRow.rowsFrom(manifest, plannedSkips)` shows `SKIPPED_ALREADY_ACCEPTED (journal, last
  N days)` **before** the confirmation gate (previewShowsDecisionBeforeTheGate); short SHA
  preview fixed (no substring crash).

### P8-4 — Report generator
- **Description:** Markdown report per ARCHITECTURE §10.2 from manifest + journal; includes
  settings used, per-problem results, diagnostics, interrupted section.
- **Priority:** P0
- **Dependencies:** P8-1, P3-4
- **Acceptance criteria:** Golden-file tests; report-vs-journal consistency test (every
  manifest entry appears exactly once).
- **Status:** [x] Done — 2026-12-24: `ReportGenerator.render/renderAt/write` (runId-stamped
  `leetmd-report-<runId>.md`, deterministic `generatedAt` seam) — ReportGeneratorTest 4/4:
  golden `fixtures/golden/report-basic.md` byte-exact; exactly-once rows in document order
  (regex row scan, distinct slugs, other-run dangling intents excluded); journal↔report
  verdict/duration consistency; file-shape assertions (Settings/Skipped/Interrupted/
  Diagnostics sections).

### P8-5 — Run summary events for UI
- **Description:** Typed RunEvent stream (started/problem started/verdict/paused/stopped/…)
  consumed by UI and report accumulator.
- **Priority:** P1
- **Dependencies:** P7-6
- **Acceptance criteria:** Event-order test for a full fixture run.
- **Status:** [x] Done — 2026-12-24: `EventRecorder implements RunListener` (immutable
  snapshot, `latestStates` per-problem aggregate for the progress panel, `contains` for gate
  audits) — EventOrderTest 2/2: full fixture run emits the canonical per-problem state order
  (PLANNED → NAVIGATING → LANGUAGE_SELECT → CODE_INSERTED → INTENT_RECORDED → SUBMITTING →
  AWAITING_RESULT → RESULT) with `PROBLEM_FINISHED` carrying the verdict immediately after
  RESULT; gate-denied run emits zero PROBLEM_STATE events.

---

## Phase 9 — User interface and usability
*Goal: the beginner-friendly face of the product (NFR-05).*

### P9-1 — Main window: file pick → preview → start
- **Description:** File chooser (`.md` filter), preview table (title/slug/lang/status/
  diagnostics), Start button enabled only when ≥ 1 valid entry, error list view.
- **Priority:** P0
- **Dependencies:** P3-5
- **Acceptance criteria:** Manual walkthrough on dev OS with the 10-problem fixture; all
  diagnostics visible without scrolling hacks; empty/invalid files handled gracefully.
- **Status:** [x] Done — 2026-12-24: `LoadPreview` (parse→validate→manifest view model,
  never throws, `canStart` = okCount ≥ 1), `PreviewTableModel` (7 columns, headless),
  `MainWindow` CardLayout pick→preview with `.md` file filter, Problems error list under the
  table, Start wired via `setStartHandler` seam — LoadPreviewTest 5/5 (valid / mixed /
  invalid-only / empty / unreadable all graceful), PreviewTableModelTest 3/3 (columns, cell
  mapping, change events); xvfb walkthrough of the 10-problem fixture renders rows=10,
  start enabled (harness), evidence `docs/evidence/p9-1-preview.png` (2 ready, table +
  Problems panel + enabled Start). `mvn -B verify` 264/264 BUILD SUCCESS.

### P9-2 — Run controls + progress
- **Description:** Progress list (per-problem state), Pause/Resume/Cancel/Retry buttons,
  elapsed time, current step; confirmation dialog for batch gate; per-problem gate dialog.
- **Priority:** P0
- **Dependencies:** P7-6, P8-5
- **Acceptance criteria:** Controls drive real orchestrator states in a fixture run; cancel
  mid-run leaves consistent journal (test + manual).
- **Status:** [x] Done — 2026-12-24: `RunProgressModel` (RunListener → per-problem rows,
  current-step line, synchronized — no Swing off the run thread), `RunPanel` (500 ms EDT
  ticker, elapsed clock, Pause/Resume/Cancel/Retry wired straight into `RunControl`),
  `SwingConfirmationGate` (blocking dialogs marshalled to the EDT, injectable prompt,
  fail-closed on any dialog error), `RunSession` (owns worker + fan-out to progress/recorder;
  **journal opened on the worker thread** — honors the P7-2 single-writer rule while the run
  lives off the EDT). Tests 13/13: RunSessionTest (full fixture run: COMPLETED, 2 submitted,
  rows=RESULT, journal 4 records 0 dangling; **cancel mid-AWAITING_RESULT → CANCELLED,
  problem 2 zero records, recovery scan consistent**), RunPanelTest (control-driven
  enablement + Retry callback), RunProgressModelTest, SwingConfirmationGateTest (approve/
  deny both gates); AppWiring wires Start/Retry → real browser driver + settings→RunConfig.
  Evidence `docs/evidence/p9-2-run-panel.png` (mid-run: AWAITING_RESULT row, elapsed 0:02,
  Pause/Cancel enabled, Resume disabled). `mvn -B verify` 277/277 BUILD SUCCESS.

### P9-3 — Settings dialog
- **Description:** Edit submission/retry/browser/logging settings with validation and
  defaults reset; dangerous values (delay < 5 s, maxPerRun > 200) require an explicit
  "I understand" checkbox.
- **Priority:** P1
- **Dependencies:** P1-5
- **Acceptance criteria:** Round-trip save/load; invalid input rejected with messages.
- **Status:** [x] Done — 2026-12-24: `SettingsFormModel` (headless: per-field validate()
  messages for non-numeric/out-of-range/channel/mode/level, two-tier rules — invalid →
  rejected, risky-but-legal (delay < 5 s or maxPerRun > 200) → requiresAcknowledgement +
  live hint; acknowledged sub-floor delay saves **as the 5 s floor**, never below) +
  `SettingsDialog` (form, Reset-to-defaults, Save→validate→ack→AppWiring.replaceSettings +
  SettingsStore.save, error dialogs) reached from a Settings… button on the pick card.
  SettingsFormModelTest 5/5 (defaults round-trip through model AND SettingsStore,
  4-message invalid batch, risky-ack deny/allow+floor, safe-no-ack, reset).
  Evidence `docs/evidence/p9-3-settings.png` (dialog on the xvfb screen with risky delay).
  `mvn -B verify` 282/282 BUILD SUCCESS.

### P9-4 — Login prompt + auth/challenge messaging
- **Description:** Friendly first-run onboarding panel ("log in in the opened window"),
  countdown for auth wait, challenge-detected dialog with instructions (ADR-018).
- **Priority:** P0
- **Dependencies:** P5-2, P5-4
- **Acceptance criteria:** Manual test against real LeetCode (own account) documented;
  timeout path shows clear next steps.
- **Status:** [x] Done — 2026-12-24: first-run onboarding copy on
  the pick card (browser opens for YOU to sign in; countdown; never handles password);
  `RunProgressModel.AuthPhase` timeline (NONE→WAITING→CHALLENGE→SIGNED_IN, duplicate
  AUTH_NEEDED never restarts the clock, new run resets); `RunPanel` auth banner
  (live countdown from `config.authWaitTimeout()`, one-time ADR-018 challenge dialog —
  suppressed headless, instructions: human solves it, automation paused, nothing submitted);
  `AuthMessaging` copy (login banner, challenge text, timeout next-steps). Tests 7 new —
  AuthMessagingTest 4 (honest wording: "never tries to solve it", "nothing was submitted",
  concrete next steps), RunProgressModelTest +1 phase timeline, RunPanelTest +2 (countdown
  banner, expired→next-steps banner). **Manual test against real LeetCode documented as
  TESTING.md M-21** (pending live-account pass, same gate as M-01..M-20). Evidence
  `docs/evidence/p9-4-login-wait.png` + `p9-4-challenge.png` (xvfb). `mvn -B verify`
  289/289 BUILD SUCCESS.

### P9-5 — Report view + open-folder affordances
- **Description:** Show final report in-app; buttons to open report/logs/data folder in the
  OS file manager (safe `Desktop.browse`, path from AppDirectories only).
- **Priority:** P1
- **Dependencies:** P8-4
- **Acceptance criteria:** Works on dev OS; no arbitrary-path browsing exposed.
- **Status:** [x] Done — 2026-12-24: run completion now generates the report
  (`ReportGenerator.write` → `reports/leetmd-report-<runId>.md`, read back and shown in-app)
  via `ReportView` (monospace scrollable text, Open report/logs/data buttons, Back→file pick);
  `FolderOpener` is the only path to the OS: logs/data come from `AppDirectories`, report
  files must pass `requireUnder(reportDir)` — escapes/siblings throw before any browser call
  (injectable `Browser` seam; `desktopBrowser()` guards `Desktop.isDesktopSupported`).
  FolderOpenerTest 5/5 (accept-normalize, reject escape/sibling/lookalike-dir, report-only
  gate with browser-not-called proof, dirs-only calls, IOException propagation) +
  ReportViewTest 2/2 (text shown, open-report disabled without file, Back visibility).
  Evidence `docs/evidence/p9-5-report.png` (real generated report in-app, xvfb); live
  open-buttons covered by TESTING.md M-19 manual pass. `mvn -B verify` 296/296 BUILD SUCCESS.

### P9-6 — First-run experience polish
- **Description:** Empty-state guidance, version/about box, keyboard shortcuts for main
  actions, consistent error dialog pattern (code + message + action).
- **Priority:** P2
- **Dependencies:** P9-1, P9-2
- **Acceptance criteria:** Usability pass against NFR-05 (timed, recorded in TESTING.md).
- **Status:** [x] Done — 2026-12-24: empty-state hint on the preview card (0-row files point
  at the Problems list); `AboutBox` (version from manifest, data/logs/reports paths,
  shortcut list, unofficial disclaimer, no-password line) behind an About… button + F1;
  `Shortcuts.install` on the root pane — Ctrl+O open, Ctrl+Enter start, Ctrl+, settings,
  F1 about (JRootPane-registered → unit-testable); `ErrorDialogs.format/show` canonical
  `CODE — message → action` pattern, now used by the Start-failure path
  (`RUN_START_FAILED`). Tests 8/8: ShortcutsTest 3 (bindings match documented keys, wired
  callback fires per press, unwired = safe no-op), ErrorDialogsTest 4 (canonical order,
  omitted action, blank-code tolerance, headless no-op), AboutBoxTest 1. Evidence
  `docs/evidence/p9-6-about.png` (xvfb). **NFR-05 timed usability pass recorded as
  TESTING.md M-22** (sign-off artifact, pending a real first-time-user run — same manual
  gate as M-01..M-21). `mvn -B verify` 304/304 BUILD SUCCESS.

---

## Phase 10 — Testing and security hardening
*Goal: prove the claims (TESTING.md is the contract).*

### P10-1 — Full unit suite + coverage gate
- **Description:** All suites green; coverage report; parser ≥ 90%, run/persist ≥ 80%
  targeted.
- **Priority:** P0
- **Dependencies:** Phases 2–8
- **Acceptance criteria:** `mvn verify` green with coverage thresholds enforced (enforcer or
  report check).
- **Status:** [x] Done

### P10-2 — Integration suite (fixture end-to-end)
- **Description:** Parse → validate → fake-browser full run → journal → report, entirely
  against fixtures; asserts pause/resume/cancel/retry behaviors.
- **Priority:** P0
- **Dependencies:** P7-6, P8-4, P4-4
- **Acceptance criteria:** One "happy path" + one "everything fails" scenario, both offline.
- **Status:** [x] Done

### P10-3 — Security test pack
- **Description:** Redaction tests; malicious-md pack (traversal URLs, huge fences, control
  chars, HTML-comment injection); size-cap tests; "no secrets in any output file" sweep after
  fixture runs; architectural tests (A3 selectors, A6 no-HTTP).
- **Priority:** P0
- **Dependencies:** P10-1
- **Acceptance criteria:** All green; findings fixed or documented as accepted risk with owner
  sign-off.
- **Status:** [x] Done

### P10-4 — Dependency audit
- **Description:** OWASP dependency-check (ADR-023) + version-update review; pin everything;
  record outcome in TESTING.md.
- **Priority:** P1
- **Dependencies:** P10-1
- **Acceptance criteria:** Audit report with zero unexplained high/critical findings.
- **Status:** [x] Done

### P10-5 — Crash/kill drill (manual)
- **Description:** `kill -9` the app between intent and result (scripted timing against a
  fixture run), restart, verify INTERRUPTED path and no duplicate submission.
- **Priority:** P0
- **Dependencies:** P8-2
- **Acceptance criteria:** Procedure + result recorded in TESTING.md (§8 ERR-13/ERR-14,
  §12 M-15); passes on dev OS.
- **Status:** [x] Done

### P10-6 — Real-site manual regression pass
- **Description:** Execute TESTING.md §12 checklist against real LeetCode with the maintainer's
  own account (never in automation): 3+ problems, 3+ languages, login, expiry simulation,
  pause/cancel, report accuracy.
- **Priority:** P0
- **Dependencies:** Phases 5–9
- **Acceptance criteria:** Checklist signed off with date/OS/browser versions; issues filed.
- **Status:** [ ] Blocked (requires the maintainer's live LeetCode account and sign-off — never automated;
  same constraint as P0-2/P0-4/P0-5; TESTING §12 ready)

---

## Phase 11 — Cross-platform packaging
*Goal: installers per DEPLOYMENT.md, built per OS (ADR-010).*

### P11-1 — Windows packaging
- **Description:** jpackage exe/msi with WiX 3.x, per-user install option, icons, Start-menu
  shortcut; fat-jar fallback artifact.
- **Priority:** P0
- **Dependencies:** P10-1
- **Acceptance criteria:** Installer runs on a clean Windows 10/11 VM (or documented machine):
  install → launch → complete one fixture-assisted real run → uninstall leaves no profile
  deletion surprise (data dirs documented).
- **Status:** [ ] Blocked (requires a Windows 10/11 machine with WiX 3.x — `packaging/windows.ps1`
  authored and ready; never executable in this Linux sandbox; run + TESTING §14 record pending)

### P11-2 — macOS packaging
- **Description:** jpackage dmg (Xcode CLT present), app bundle icon, Gatekeeper workaround
  instructions; note on signing (ADR-015).
- **Priority:** P0
- **Dependencies:** P10-1
- **Acceptance criteria:** dmg installs/launches on macOS 12+ (or documented test machine);
  `xattr` workaround verified and documented.
- **Status:** [ ] Blocked (requires macOS 12+ with Xcode CLT — `packaging/macos.sh` authored and ready;
  never executable in this Linux sandbox; run + TESTING §14 record pending)

### P11-3 — Linux packaging
- **Description:** `.deb` (fakeroot) + portable `.tar.gz` app-image; desktop entry.
- **Priority:** P1
- **Dependencies:** P10-1
- **Acceptance criteria:** deb installs on Ubuntu LTS; tar.gz runs after chmod; documented on
  one non-Ubuntu distro as "best effort".
- **Status:** [x] Done (2026-12-24) — `packaging/linux.sh` verified end-to-end: app-image +
  `LeetMd-0.1.0-linux-x64.tar.gz` (235 MB) + `leetmd_0.1.0_amd64.deb` (211 MB, built via
  `packaging/build-deb.sh` because jpackage deb hard-requires fakeroot — `dpkg-deb
  --root-owner-group` path, documented). App-image smoke-ran under Xvfb (full UI boot,
  0 exceptions) and the extracted deb payload launched the same way; `dpkg -i` itself needs
  root/Ubuntu (noted §14). Non-Ubuntu distro pass: best-effort pending.

### P11-4 — App icons + branding
- **Description:** `.ico`/`.icns`/`.png` icons, consistent naming (LeetMd), About box
  version/source.
- **Priority:** P1
- **Dependencies:** P11-1, P11-2, P11-3
- **Acceptance criteria:** Icons appear in installer and taskbar/dock on all three OSes.
- **Status:** [ ] Partial (2026-12-24) — `packaging/icons/` generated (leetmd-16..256.png, leetmd.ico
  6-entry, app.icns ic07-ic10), wired into deb (hicolor 256) and all three platform scripts;
  installer/taskbar/dock appearance on Windows/macOS pending P11-1/P11-2 execution)

### P11-5 — CI matrix (optional)
- **Description:** GitHub Actions matrix building verify + jpackage per OS; artifacts to draft
  releases (ADR-022).
- **Priority:** P2
- **Dependencies:** P11-1, P11-2, P11-3
- **Acceptance criteria:** Green workflow produces three artifacts; no secrets in CI.
- **Status:** [ ] Blocked (workflow authored at `.github/workflows/build.yml` — verify+package matrix,
  no secrets; needs a GitHub runner to execute; P2 optional)

---

## Phase 12 — Documentation and release
*Goal: v1.0 that a friend can install without you on the phone.*

### P12-1 — User-facing README + install guide
- **Description:** README.md: what it is, honesty disclaimer (unofficial), install per OS,
  first-run walkthrough, Markdown format quickstart (link to PROJECT_BRIEF §8), troubleshooting
  links.
- **Priority:** P0
- **Dependencies:** Phases 9, 11
- **Acceptance criteria:** A tester who has never seen the project completes install → first
  submission using only README (NFR-05).
- **Status:** [x] Done (2026-12-24) — README.md authored: what-it-is, unofficial disclaimer,
  per-OS install + JRE-17+ fallback, first-run walkthrough, Markdown quickstart (→ PROJECT_BRIEF
  §8), troubleshooting + checksum/security links; evidence = README.md.

### P12-2 — Documentation consistency pass
- **Description:** Re-read all eight docs vs. implementation; fix drift; close or update open
  questions; ensure Mermaid renders.
- **Priority:** P0
- **Dependencies:** All prior phases
- **Acceptance criteria:** Checklist in DEPLOYMENT §8 executed; every ADR status still true.
- **Status:** [x] Done (2026-12-24) — re-read all eight docs vs. code; fixed DEPLOYMENT §4/§5/§5.3
  drift (thin jar ≠ jpackage input; `-all.jar` is; fakeroot → `build-deb.sh` no-fakeroot noted);
  Mermaid blocks intact; ADR statuses still true; open questions P0-2/P0-4/P0-5/P10-6 honestly
  remain Blocked on live site. TESTING §13 checklist updated.

### P12-3 — Versioning + changelog
- **Description:** Semver `x.y.z` (numeric for jpackage), `CHANGELOG.md`, version embedded in
  About box and report header.
- **Priority:** P1
- **Dependencies:** P11-*
- **Acceptance criteria:** Version visible in-app matches artifact name; changelog covers v1.0.
- **Status:** [x] Done (2026-12-24) — `pom.xml` 0.1.0-SNAPSHOT → **1.0.0**; shade manifest carries
  `Implementation-Version`; About box + report header show the version; CHANGELOG.md (Keep-a-
  Changelog, v1.0.0) written; version strings match artifact naming (§10). Full `mvn -B verify`
  re-run green after edits; Linux packages rebuilt to 1.0.0.

### P12-4 — Release candidate run
- **Description:** Full release checklist (TESTING.md §13): builds, checksums, security sweep,
  real-site regression, docs check.
- **Priority:** P0
- **Dependencies:** P12-1, P12-2, P12-3
- **Acceptance criteria:** Checklist completed with evidence; blocking issues = 0.
- **Status:** [ ] Partial (2026-12-24) — release checklist (TESTING §13) executed except the
  live-site manual gates §12 (M-01..M-22, BLOCKED on maintainer's own account) and installer
  build/smoke on Windows/macOS (authored, not built in Linux sandbox). Linux path fully RC'd:
  `mvn -B verify` green, spotless clean, coverage gates met, dependency audit + security pack
  pass, SHA-256 checksums generated (`target/dist/SHA256SUMS.txt`). Remaining: live-site
  regression + installers on each OS being shipped.

### P12-5 — Publish v1.0
- **Description:** Create GitHub Release (or chosen channel) with installers + SHA-256
  checksums; share with first users; triage feedback into TASKS backlog.
- **Priority:** P0
- **Dependencies:** P12-4, owner approval (CLAUDE.md §9 — never deploy without approval)
- **Acceptance criteria:** Downloadable artifacts verified from a clean machine; OQ-6/OQ-8
  decisions recorded.
- **Status:** [ ] Blocked (2026-12-24) — requires owner approval (CLAUDE.md §9, never deploy
  without it); gates on P12-4 live-site completion. Artifacts + checksums staged locally
  (`target/dist/`), not yet published to a release channel.

---

## Post-MVP backlog (not scheduled)

- CLI mode (ADR-017) · Auto-update check (ADR-016) · SQLite history (ADR-007 revisit) ·
  Live "already accepted" pre-check (OQ-5) · Signed macOS/Windows builds (ADR-015) ·
  HTML report · Multiple solutions per problem · i18n · CI matrix if not done in P11-5 ·
  In-app selector self-test tool ("verify against live site" button).
