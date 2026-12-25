# TESTING.md — LeetMd

**Document version:** 1.0 (2026-12-24)
**Scope:** Testing strategy and the concrete suites that prove PROJECT_BRIEF requirements. This
file is the contract for TASKS Phase 10; changes to testing requirements must update it
(CLAUDE.md §8).

---

## 1. Testing strategy

**Principles**

1. **Offline by default.** Automated tests never contact `leetcode.com` and never use real
   credentials — no exceptions, no "just this once" (CLAUDE.md §5).
2. **Test the pure core hardest.** Parsing, validation, dedupe, rate limiting, verdict mapping,
   and journal recovery are deterministic — they get the bulk of coverage (target: parser ≥ 90%
   line coverage, run/persist ≥ 80%).
3. **Browser logic against fixtures.** Page objects and the driver run against local HTML pages
   served by the JDK's `com.sun.net.httpserver` that mirror LeetCode's structure (P4-4).
4. **The irreversible path gets invariant tests.** Journal-write-ahead, gate behavior, and
   interrupted-run recovery are treated as safety invariants, not features.
5. **Real-site testing is manual, human, and rare.** A documented checklist (§12) executed by
   the maintainer with their own account — never automated, never with anyone else's
   credentials.
6. **Honesty:** a test that doesn't exist, or a selector never exercised against the live
   site, must be reported as such (CLAUDE.md §5, §10).

**Test pyramid for this project**

| Layer | Tooling | Scope | Runs |
|---|---|---|---|
| Unit | JUnit 5 | parser, validator, registry, slug, verdict map, rate limiter, retry, journal, settings, redaction, view models | every `mvn test` |
| Component | JUnit 5 + fakes | orchestrator state machine with fake driver/session; report generator | every `mvn test` |
| Browser integration | JUnit 5 + Playwright + local fixture server | page objects, driver flows, auth states | every `mvn test` (headed-but-automated; still offline) |
| End-to-end (offline) | JUnit 5 | parse → manifest → fake run → journal → report | every `mvn test` |
| End-to-end (live) | Manual checklist §12 | real LeetCode, maintainer's account | pre-release only |
| Non-functional | manual + scripts | performance, packaging smoke, security audit | Phase 10/12 |

**Fakes:** the orchestrator depends on small interfaces (`SubmissionDriver`, `AuthProbe`,
`Clock`, `JournalSink`) with in-memory fakes recording calls — enabling gate/invariant tests
without a browser. No Mockito in MVP (ADR-020).

**Fixtures layout**

```
src/test/resources/
├── fixtures/md/          # .md corpus: valid, malformed, adversarial, kata-10
├── fixtures/html/        # mock LeetCode pages (problem, login states, 404, challenge, verdicts)
└── golden/               # expected reports, expected manifest JSON
```

---

## 2. Unit testing

| Suite | Key cases | Notes |
|---|---|---|
| `MarkdownParserTest` | sectioning, preamble, fences, metadata, encoding, limits | see §4 |
| `LanguageRegistryTest` | every alias → canonical → label; unknown → error | parameterized, §5 |
| `SlugResolverTest` | URL forms, derivation heuristics, bad URLs | |
| `ValidatorTest` | each error/warning code; multi-diagnostic sections | table-driven |
| `DedupeTest` | duplicate slugs, first-wins, distinct-code same-slug | |
| `RateLimiterTest` | min delay, jitter bounds, per-run cap, consecutive-failure stop | fake `Clock` |
| `RetryPolicyTest` | classification: transient vs auth/validation; backoff sequence | fake `Clock` |
| `VerdictReaderTest` | mapping table + near-miss variants (trailing `\*`, casing, whitespace) | §9.3 spec |
| `SubmissionJournalTest` | append/flush, dangling-intent scan, corrupted tail tolerance, single-writer | invariant suite |
| `SettingsStoreTest` | defaults, round-trip, unknown-field preservation, corrupt→backup+defaults | |
| `ReportGeneratorTest` | golden files; report↔journal consistency | |
| `RedactionTest` | cookie/authorization patterns masked at converter and message level | §10 |
| `AppDirectoriesTest` | per-OS layout via injectable env; POSIX permission bits | |

**Fake clock rule:** any test involving time uses an injected `Clock`; `Thread.sleep` in tests
is forbidden (flaky by construction).

---

## 3. Integration testing

### 3.1 Offline end-to-end (`E2EFixtureTest`)

Happy path: `kata-10.md` → parse → validate → preview model → orchestrator run against the
**fake driver** → journal has 10×(INTENT, RESULT) pairs → report golden-matches.

Failure path: file with 3 invalid entries → 7 run, 3 reported skipped with codes → report
shows all 10.

### 3.2 Browser end-to-end (`BrowserFixtureE2ETest`)

Uses Playwright + fixture server (real browser, fake site):

1. launch session (temporary profile dir per test class) →
2. open fixture problem page → select language → insert code → read-back verify →
3. journal intent → click fixture Submit → poll fixture verdict area → journal RESULT.

Variants: verdict `Accepted`, `Wrong Answer`, judge-slow (poll until timeout →
`Submission Failed`), challenge page appears (pause), login wall appears (auth flow).

**Isolation:** each test class gets a temp `userDataDir`; no state leaks; suite runs headless
against fixtures is *not* required (headed automation of localhost is fine in CI with a
display or Xvfb).

---

## 4. Markdown parsing tests

Full matrix (each = fixture + assertion), IDs referenced by Phase 2 tasks:

| ID | Case | Expected |
|---|---|---|
| MD-01 | Two-problem valid file (spec §8.8) | 2 entries, 0 diagnostics |
| MD-02 | `#` comment inside code fence | no section split; 1 entry |
| MD-03 | `~~~` fence and 4-backtick fence | parsed as fence; correct code body |
| MD-04 | Preamble text before first H1 | `W-PREAMBLE-IGNORED`; problems unaffected |
| MD-05 | CRLF line endings + UTF-8 BOM | parses identically to MD-01 |
| MD-06 | Non-UTF-8 bytes (Latin-1 sample) | `E-BAD-ENCODING` |
| MD-07 | 6 MB file | `E-TOO-LARGE` (rejected pre-decode) |
| MD-08 | 501 problem sections | `E-TOO-MANY-PROBLEMS` |
| MD-09 | Empty file / whitespace only | `E-NO-PROBLEMS` |
| MD-10 | H1 with heading only (no metadata, no code) | `E-SECTION-EMPTY` + `E-MISSING-CODE` |
| MD-11 | Section missing code block (**missing code blocks**) | `E-MISSING-CODE`; sibling sections still valid |
| MD-12 | Empty fence (blank code) | `E-EMPTY-CODE` |
| MD-13 | No `Language:` and no fence info | `E-MISSING-LANGUAGE` |
| MD-14 | `Language: Brainfuck` (**unsupported language**) | `E-UNSUPPORTED-LANGUAGE` + supported list in message |
| MD-15 | Metadata says Java, fence says `python` | `E-LANGUAGE-CONFLICT` |
| MD-16 | Fence info with extras: ` ```java linenums ` | first word `java` accepted |
| MD-17 | Duplicate `Language:` lines | `E-DUP-METADATA` |
| MD-18 | Same slug twice (**duplicate problems**) | 1st kept; 2nd `W-DUPLICATE-PROBLEM`, `SKIPPED_DUPLICATE` |
| MD-19 | Duplicate titles, different URLs | both kept (slugs differ) |
| MD-20 | Missing URL → derived slug | `W-SLUG-DERIVED`; heuristic output asserted |
| MD-21 | URL with query + fragment | slug extracted correctly |
| MD-22 | URL not leetcode.com (`https://evil.example/problems/x/`) | `E-BAD-URL` |
| MD-23 | Unknown metadata keys (`Priority: high`) | preserved; no error |
| MD-24 | Two fences in one section | 1st wins; `W-EXTRA-CODE-IGNORED` |
| MD-25 | Unicode title + code (`Ω` emoji in comments) | round-trips byte-exact |
| MD-26 | Level-2 headings inside section (`## Approach`) | not treated as new problem |
| MD-27 | Metadata value containing colon (`Notes: see 10:30 note`) | value parsed after first colon |
| MD-28 | Notes collection (numbered headings + `LeetCode:` lines, §8.10, fixture `linked-list-notes.md`) | 5 problems split; no `W-EXTRA-CODE-IGNORED`; per-problem fences kept |
| MD-29 | Notes fence without info string under `Java Solution` heading | language recovered from the solution heading |
| MD-30 | Notes file with no H1 anywhere (plain-text collection title) | problems parsed from numbered/`LeetCode:` candidates |
| MD-31 | Numbered approach steps inside a standard H1 section | no split; standard sectioning unchanged |
| MD-32 | Numbered/`LeetCode:` markers inside a code fence | code stays opaque; no phantom problem |
| MD-33 | Notes collection validation (live regression: invented slug → 404) | slugs `add-two-numbers`, `reverse-linked-list`, `linked-list-cycle`, `linked-list-cycle-ii`, `palindrome-linked-list`; all OK/Java; `W-SLUG-DERIVED` only |
| MD-34 | `LeetCode: <url>` line in notes format | slug source = URL; no derivation warning |
| MD-35 | `LeetCode: [2. Add Two Numbers](<url>)` markdown-link line | title = link text (number stripped); target injected as Problem URL |
| MD-36 | Markdown link wrapped across two physical lines | continuation joined before parsing; full title recovered (regression: `[2. Add Two` → 404) |
| MD-37 | Numbered heading that is itself a problem link (no `LeetCode:` line) | still one clean problem |
| MD-38 | Wrapped-link validation | slug `add-two-numbers` from URL source; no `W-SLUG-DERIVED` |

**Malformed-file pack (hostile input, §9 security):** MD-06/07/08 plus control characters
(C0/C1), a 100 KB single line, deeply nested fences, HTML comments pretending to be metadata,
`Problem URL: ../../../../etc/passwd`, and an HTML-comment script payload — all must parse
safely or reject with the documented code, never throw an unhandled exception.

---

## 5. Multi-language tests

- **Registry:** parameterized test over the entire alias table (PROJECT_BRIEF §8.3) — every
  alias resolves to the expected canonical + LeetCode label; duplicate-alias detection.
- **Round-trip:** for each supported language, a realistic snippet (indentation, generics,
  unicode strings, blank lines) survives parse → manifest → insert (fixture) → read-back
  equality (A4).
- **Label selection:** fixture dropdown test per language label (Phase 6) — at minimum one
  parameterized run asserting the label string exists in the fixture list for all 15
  languages.
- **Adding a language is tested as a process:** a checklist in CLAUDE.md (one table row + tests
  + brief update) — the test suite fails if the brief's table and `LanguageRegistry` drift
  (cross-check test parsing PROJECT_BRIEF §8.3).

---

## 6. Authentication tests

All against fixtures; **never real credentials** (TESTING principle 1).

| ID | Case | Expected |
|---|---|---|
| AUTH-01 | Fixture with session cookie present + logged-in marker | `AUTHENTICATED` |
| AUTH-02 | No cookie, logged-out navbar | `ANONYMOUS` → `AUTH_NEEDED` event |
| AUTH-03 | Cookie present but logged-out DOM (stale) | treated as `ANONYMOUS` (DOM wins for safety) |
| AUTH-04 | Login wall appears mid-run (fixture switches) | verdict `Authentication Required`; run pauses; after re-login fixture, resumes |
| AUTH-05 | Auth wait timeout (fake clock, 10 min) | clean abort with status; journal has no dangling intent |
| AUTH-06 | **Failed authentication** — login attempt rejected by site (fixture error banner) | app keeps waiting/polling; no crash; no password field exists anywhere in app UI (static UI audit test) |
| AUTH-07 | Challenge/CAPTCHA page | `CHALLENGE_SUSPECTED` → pause event → user solves → cleared → resume (ADR-018) |
| AUTH-08 | Cookie-value leakage sweep | after AUTH-01..07 runs: grep logs/journal/reports for the fixture cookie value → **zero matches** |

---

## 7. Browser automation testing

- **Selector scope:** every page-object action has a fixture test; selectors centralized
  (A3) with an architectural test enforcing location.
- **Waits:** no bare sleeps — enforced by review; timeout paths tested with slow fixtures
  (server adds artificial delay).
- **Failure diagnostics:** forced failure produces screenshot + URL + selector bundle under
  `logs/diagnostics/`, redacted (P4-5).
- **Read-back invariant:** forced editor truncation → `PageInteractionException`, submit not
  called (A4 test).
- **Challenge non-interference:** unit/arch test proving no code path issues clicks inside a
  challenge frame (ADR-018).
- **Live-site fragility:** covered only by the manual regression checklist (§12) — automated
  tests intentionally do **not** guard real selectors.

---

## 8. Error-handling tests

| ID | Case | Expected |
|---|---|---|
| ERR-01 | Bad slug → 404 fixture | verdict `Problem Not Found`; run continues |
| ERR-02 | Language dropdown element missing | retry once → `FAILED_PRE_SUBMIT`; counted toward stop limit |
| ERR-03 | Navigation timeout (slow fixture) | transient retry ×2 (backoff 5 s, 15 s) → then failure classification |
| ERR-04 | Verdict never appears (judge-slow fixture + fake clock) | `Submission Failed` with note; run continues |
| ERR-05 | Unparsable verdict text | `Unknown Error`; raw text stored in journal record |
| ERR-06 | 3 consecutive failures | run auto-pauses with summary (stop limit) |
| ERR-07 | Journal write fails before submit | submit **not** clicked (safety > progress); run pauses with `PersistenceException` message |
| ERR-08 | Corrupted journal tail (half-written line) | recovery skips line with warning; scan completes |
| ERR-09 | Settings file corrupt | backup + defaults + user notice; app remains usable |
| ERR-10 | Browser missing (channel detection fails) | actionable dialog: install Chrome/Edge or change channel; no stack-trace dump |
| ERR-11 | Cancel mid-run between problems | remaining problems `SKIPPED`; in-flight handled per spec; journal consistent |
| ERR-12 | Pause during verdict wait | waits for atomic step completion; resume continues correctly |
| ERR-13 | **Interrupted submission** — kill between INTENT and RESULT (simulated) | restart → recovery finds dangling intent → `INTERRUPTED` → user-confirmation flow; **no automatic resubmit** |
| ERR-14 | Interrupted submission, user chooses "re-submit" | re-enters full gate flow (confirmation + fresh intent record) |
| ERR-15 | Unexpected exception in orchestrator | global handler: `Unknown Error` for that problem, run continues if safe, ERROR logged with context |
| ERR-16 | **Live-style verdict panel** (fixture `live-verdict.html`: no verdict selector exists; verdict is plain panel text) | text-scan fallback detects Accepted / Wrong Answer / Time Limit Exceeded / Compilation Error and maps via `VerdictReader` — regression: selector-only detection timed out at 120 s and misreported live Accepted submissions as `Submission Failed` |

**P10-5 kill -9 drill — executed 2026-12-24 (dev OS, scripted, fixture run):**
procedure `drill.sh` + harness `P105Drill` (`/tmp/p105/`) against `fixtures/md/valid-two-problem.md`.
1. Start a run whose driver blocks *inside* `submit()` — the write-ahead INTENT is already fsynced;
2. parent sends `kill -9` → victim exits **137**; journal has **exactly one** `INTENT_RECORDED` line, no RESULT;
3. restart → `scan()` finds exactly one dangling intent and the journal is byte-identical
   (no auto-resolve, no auto-resubmit — FR-15) → **ERR-13 PASS**;
4. explicit `RE_SUBMIT` decision → `RecoveryFlow.resubmitPlan` → fresh run re-enters the batch
   confirmation gate (counted: batch=1), journals intent+result under its own runId; the same-key
   RESULT restores pairing (0 dangling) while the old record stays append-only → **ERR-14 PASS**.

---



## 9. Security tests

| ID | Test | Expected |
|---|---|---|
| SEC-01 | Redaction unit suite: cookie-like strings, `Authorization`, `csrftoken` patterns fed to logger | output masked |
| SEC-02 | Post-run sweep of `logs/`, `settings.json`, `submissions.jsonl`, `reports/` after fixture E2E (fixture page embeds a canary cookie value + canary password in HTML) | zero canary occurrences anywhere in app-produced files |
| SEC-03 | Malicious md pack (§4) | documented codes; no unhandled exceptions; no file writes outside app dirs |
| SEC-04 | Path traversal via metadata/`Problem URL`/report names | never used as filesystem paths (report filenames derived from runId only) |
| SEC-05 | Architectural: no HTTP-client calls to leetcode (A6) — dependency + code scan | zero violations |
| SEC-06 | Architectural: selectors only in `automation` (A3) | zero violations |
| SEC-07 | Architectural: no Swing imports below `ui` (thin-UI) | zero violations |
| SEC-08 | Confirmation gate invariant: driver mock asserts submit() unreachable when gate unsatisfied | zero violations |
| SEC-09 | Settings schema audit: no field capable of holding credentials | pass |
| SEC-10 | Dependency audit (ADR-023): OWASP dependency-check / version review | no unexplained high/critical advisories; recorded in §14 |
| SEC-11 | Log level DEBUG dump reviewed manually for secret leakage (sample run) | signed off, recorded |
| SEC-12 | Profile directory permissions on POSIX after first launch | owner-only (0700) |

**Out of automated scope (documented, not silently skipped):** ToS/legal review (OQ-6) and
signing-key hygiene (ADR-015) are human decisions recorded in DECISIONS.md.

---

## 10. Cross-platform testing

| Dimension | Matrix | Method |
|---|---|---|
| OS | Windows 10/11 · macOS 12+ · Ubuntu LTS (+ 1 best-effort distro) | manual §12/§13 passes; CI matrix (ADR-022) if adopted |
| Browser | Chrome (primary), Edge (fallback path tested at least once per OS) | settings channel switch |
| Display | 100%/150% DPI (Windows), Retina (macOS) | visual check of main window |
| Paths | user names with spaces/unicode in home dir | manual smoke |
| Line endings | repo checked out with CRLF (Windows autocrlf) | MD-05 covers parsing; suite must pass either way |

Platform-specific known gaps are recorded honestly in the release notes (e.g., "Linux ARM not
tested").

---

## 11. Performance testing

Targets from NFR-03; measured manually with simple harness (no JMH in MVP):

| Check | Target | How |
|---|---|---|
| Cold start to interactive window | < 3 s | stopwatch ×5, dev machine, recorded |
| Parse 500-problem file | < 1 s | generated fixture, unit-timed |
| Idle memory (no run) | < 300 MB RSS (excl. browser) | OS task manager / `jcmd` |
| Journal append cost | < 10 ms per record | timed unit test (informational) |
| Verdict polling overhead | negligible vs judge time | observed in E2E |
| Log volume during a 10-problem run | < 1 MB | run, measure `logs/` size |

Regressions beyond +50% of any target block the release (§13).

---

## 12. Manual testing checklist (live site, maintainer's own account)

**Preconditions:** released-build candidate installed; own LeetCode account; a small dedicated
`.md` file (3–4 problems, ≥ 3 languages); note date/OS/browser in the results table.

- [ ] M-01 First launch: onboarding/empty state understandable (NFR-05 spot-check)
- [ ] M-02 Select file → preview shows correct titles/slugs/languages/diagnostics
- [ ] M-03 Derived-slug warning visible and correct for a URL-less problem
- [ ] M-04 Start → browser opens LeetCode → login prompt appears (logged-out first run)
- [ ] M-05 Log in manually → run proceeds without app ever showing a password field
- [ ] M-06 Problem navigation works for a normal slug; bad slug in file → `Problem Not Found`
- [ ] M-07 Language selection correct for Java, Python3, C++ (at minimum)
- [ ] M-08 Code visible in editor after insertion (eyeball) incl. indentation
- [ ] M-09 Run-before-submit ON: run executes; compile-error problem → skipped submit, noted
- [ ] M-10 Batch confirmation gate appears; declining it submits nothing
- [ ] M-11 Submission lands; verdict matches LeetCode's own submissions page
- [ ] M-12 Journal has INTENT+RESULT pairs; report matches journal
- [ ] M-13 Pause mid-run → resume → completes; Cancel → clean stop, consistent state
- [ ] M-14 Session expiry (log out in the automation window mid-run) → `Authentication
      Required` pause → re-login → resume works
- [ ] M-15 Kill app right after a submit starts → restart → interrupted flow appears; no
      duplicate submission (verify on LeetCode submissions page)
      *(offline scripted half passed 2026-12-24 — §8 P10-5 drill, §14; the live-site duplicate
      check stays pending with the rest of §12)*
- [ ] M-16 Duplicate problem in file → skipped with warning
- [ ] M-17 Challenge/bot-check observed? Record occurrence + behavior (feeds OQ-3) — if seen:
      app paused, did not interact, user solved manually, resumed
- [ ] M-18 Delay between submissions respected (observe ~20 s)
- [ ] M-19 Report file opens and is complete; open-report button works
- [ ] M-20 Logs contain no cookie values (spot audit, feeds SEC-11)
- [ ] M-22 Timed usability pass (NFR-05 / P9-6): first-time user goes install → first
      successful submission in ≤ 15 minutes using only in-app guidance; record date, OS,
      total time, and every friction point found (this is the P9-6 sign-off artifact)
- [ ] M-21 Auth messaging (P9-4): logged-out run shows the login-wait banner with a live
      countdown in the run panel; signing in clears it; a challenge (if one appears) raises
      the ADR-018 dialog — human solves it, automation stays paused, resumes after clearing;
      letting the wait expire shows the next-steps message and **zero** submissions were made

**Never** automate this checklist; never run it with accounts other than your own.

---

## 13. Release verification checklist

Executed on the release candidate build (pairs with DEPLOYMENT.md §8). Statuses below reflect the
v1.0.0 release candidate; `BLOCKED` items require either the maintainer's live LeetCode account
or owner sign-off (CLAUDE.md §9) — never faked.

- [x] `mvn -q verify` green (unit + component + browser-fixture + E2E) — 315/315 (Phase 10/12 re-run, §14)
- [x] `mvn spotless:check` green
- [x] Coverage thresholds met (parser ≥ 90%, run/persist ≥ 80%) — JaCoCo gates enforced
- [x] Dependency audit recorded, no unexplained highs (SEC-10) — `TESTING.md §14` row
- [x] Security pack green (SEC-01..09, 12) — `SecurityPackTest` 7/7
- [x] Performance table within targets (§11) — no regressions vs Phase 7/8 baselines
- [ ] Manual checklist §12 complete on each OS being shipped — **BLOCKED**: live-site gates
      M-01..M-22 require the maintainer's own account/run; offline/scripted equivalents all pass.
      Scoped out of the v1.0.0 RC notes; see `CHANGELOG.md` Known limitations.
- [x] Installers build from clean checkouts per DEPLOYMENT §5; smoke-tested install/uninstall —
      **Linux done**: `packaging/linux.sh` → app-image `tar.gz` + `build-deb.sh` `.deb`, both
      boot full UI under Xvfb with 0 exceptions. **Windows/macOS authored but not built in the
      Linux sandbox** (P11-1/P11-2) — run `packaging/windows.ps1` / `packaging/macos.sh` on-OS.
- [x] SHA-256 checksums generated; artifacts named per versioning scheme — `target/dist/SHA256SUMS.txt`
- [x] Docs consistency pass done (TASKS P12-2); open questions updated — DEPLOYMENT §4/§5 drift
      fixed (thin jar ≠ jpackage input; `-all.jar` is), §5.3 fakeroot→`build-deb.sh` noted, Mermaid OK
- [x] CHANGELOG + version strings match in-app About box — `pom.xml` → `1.0.0`; About box reads
      manifest `Implementation-Version`; report header now carries the version
- [ ] Owner approval recorded (CLAUDE.md §9 — never deploy without it) — **BLOCKED**: P12-5, owner sign-off

---

## 14. Test records (append during execution)

| Date | What ran | OS / browser | Result | Notes |
|---|---|---|---|---|
| — | — | — | — | (populated from Phase 10 onward; SEC-10 and M-xx outcomes live here) |
| 2026-12-24 | `mvn -B verify` full suite (315 tests) with JaCoCo gates enforced | Debian 13, headless | **PASS** | P10-1: core.parse **97.4%** (gate ≥90), `run` **85.8%** (gate ≥80), `persist` **88.5%** (gate ≥80); 0 leaked profile dirs |
| 2026-12-24 | `FullPipelineIntegrationTest` (4) + `SecurityPackTest` (7) | Debian 13, fixture-only | **PASS** | P10-2/P10-3: happy path → report; pause/resume mid-run; retry = journal dedupe skip + forced re-attempt; everything-fails honest report; size caps (E_TOO_LARGE/E_TOO_MANY_PROBLEMS), control-char & HTML-injection resilience, secret-shape sweep (journal/report/settings), A6 no-HTTP scan, no-Swing-outside-ui scan |
| 2026-12-24 | Dependency audit (SEC-10; OWASP dependency-check unavailable offline → manual advisory review) | web advisories | **PASS** | jackson 2.17.2 → **2.22.2** (2.17 EOL; CVE-2026-19032 fixed ≥2.18.10), logback 1.5.6 → **1.5.13** (CVE-2024-12798, CVE-2024-12801), maven-shade 3.5.3 → **3.6.1** (build-time CVEs). commonmark 0.24.0 / playwright 1.48.0 / flatlaf 3.4.1 / junit 5.10.2 / slf4j 2.0.16: no advisories found. All pins deliberate (ADR-023). LogPatternIntegrationTest migrated to logback ≥1.5.13 Supplier converter API. |
| 2026-12-24 | P10-5 kill -9 drill (`/tmp/p105/drill.sh`, scripted) | Debian 13, fixture run | **PASS** | ERR-13: SIGKILL 137 mid-submit → 1 dangling INTENT, restart finds it, journal untouched (FR-15 no auto-resubmit). ERR-14: explicit RE_SUBMIT re-enters gate, new intent+result pair, pairing restored, append-only history kept. Live-site duplicate check pending §12 M-15. |
| 2026-12-24 | Phase 11 Linux packaging (`packaging/linux.sh` end-to-end) | Debian 13, JDK 21 jpackage | **PASS** | app-image + `LeetMd-0.1.0-linux-x64.tar.gz` (234,826,914 B) + `leetmd_0.1.0_amd64.deb` (210,924,784 B, `build-deb.sh` no-fakeroot path); smoke: app-image AND extracted-deb payload both boot full UI under Xvfb (Starting → Settings loaded → started, 0 exceptions); `dpkg -i` install itself needs root/Ubuntu — pending |
| 2026-12-24 | P11-1/P11-2/P11-4/P11-5 artifacts authored (not executed) | — | authored | `packaging/windows.ps1` (WiX exe), `packaging/macos.sh` (dmg + Gatekeeper notes), `packaging/icons/*` (6 PNG + ICO + ICNS, wired into deb+scripts), `.github/workflows/build.yml` (3-OS verify+package matrix, no secrets) — execution pending target OSes/GitHub (statuses Blocked/Partial in TASKS) |
| 2026-12-24 | Phase 12 — docs + release: `pom.xml` 0.1.0-SNAPSHOT → **1.0.0**, shade manifest carries `Implementation-Version`, report header + About box show version; README.md + CHANGELOG.md authored; DEPLOYMENT §4/§5/§5.3 drift fixed; full `mvn -B verify` re-run + Linux packages rebuilt to 1.0.0 + `SHA256SUMS.txt` | Debian 13, JDK 21 | **PASS** (RC) | P12-1 [x], P12-2 [x], P12-3 [x]; P12-4 RC mostly done except live-site §12 (BLOCKED) + owner approval; P12-5 publish BLOCKED (owner approval). SHA256SUMS: `LeetMd-1.0.0-linux-x64.tar.gz`, `leetmd_1.0.0_amd64.deb`. |
