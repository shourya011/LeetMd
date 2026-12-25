# DECISIONS.md — LeetMd (Architecture Decision Records)

**Document version:** 1.0 (2026-12-24)

Format: numbered ADRs with **Status** ∈ {`Proposed`, `Accepted`, `Rejected`, `Superseded`}.
`Accepted` = binding for implementation. `Proposed` = chosen direction, pending verification or
owner approval — treat as unconfirmed. Decisions marked with ⚠ carry open questions (§Open
questions at the end) that must be closed before the related work is considered done.

---

## ADR-001: Java 17 as the sole implementation language
- **Status:** Accepted
- **Context:** The maintainer is a third-year B.Tech IT student learning Java/Spring. The
  product needs browser automation, a desktop UI, parsing, and packaging across three OSes.
- **Decision:** Implement everything in Java 17 (LTS) with a single Maven module.
- **Alternatives considered:**
  - *Node.js/TypeScript + Electron* — great Playwright ergonomics, but a second language for
    the maintainer, heavier binaries, and a more complex single-executable story. Rejected.
  - *Python + PyInstaller* — easy language, but fragile Playwright-driver bundling and off the
    maintainer's learning path. Rejected.
  - *C#/.NET* — capable; not the maintainer's stack. Rejected.
- **Consequences:** One toolchain to learn; jpackage packaging; slightly larger installers and
  slower startup than native (accepted, NFR-03).

## ADR-002: Desktop GUI application (Swing + FlatLaf) over CLI or web UI
- **Status:** Accepted
- **Context:** The workflow is pick-file → preview/confirm → watch progress → read report.
  Beginner-friendliness is a product requirement; no server may exist.
- **Decision:** A desktop window built with JDK-bundled Swing, modernized with FlatLaf (one
  dependency). Business logic stays outside UI classes (thin-UI rule).
- **Alternatives considered:**
  - *CLI only* — simplest packaging, but poor preview/progress UX for the target audience.
    Deferred as an optional mode (ADR-017), not the primary interface. Rejected for MVP.
  - *JavaFX* — nicer styling; adds module/jpackage complexity for marginal gain. Rejected for
    MVP; revisitable.
  - *Electron* — rejected with ADR-001.
  - *Local web UI (HTTP server + browser page)* — introduces a server and a frontend stack;
    also collides with "no unnecessary processes". Rejected.
- **Consequences:** EDT threading discipline required (CLAUDE.md §3); UI is testable only
  lightly — logic tests cover the rest.

## ADR-003: Playwright for Java as the browser automation framework
- **Status:** Accepted
- **Context:** Need reliable cross-platform control of a real Chrome/Edge: navigation, clicks,
  text entry, waiting, and reading results from a third-party site.
- **Decision:** Use official Playwright Java bindings, pinned to an exact version. Page-object
  pattern for all selectors.
- **Alternatives considered:**
  - *Selenium WebDriver* — viable, but manual waits everywhere and clunkier interaction raise
    flake and beginner burden. Rejected.
  - *Raw CDP via Java* — re-implements waiting/retry yourself; low-level protocol churn.
    Rejected.
  - *Puppeteer/Playwright in Node* — forces a Node runtime or bundler chain. Rejected.
- **Consequences:** Dependency budget grows by Playwright (~large jar with bundled driver —
  size verified in Phase 0, OQ-2); test fixtures must mimic real DOM (TESTING.md).

## ADR-004: Authentication via a dedicated persistent browser profile (user logs in themselves)
- **Status:** Accepted
- **Context:** Privacy-first requirement: never touch passwords or export cookies. LeetCode
  login must persist between runs. Chrome does not support automating the user's default
  profile, and CDP attach requires awkward manual browser launch.
- **Decision:** Playwright `launchPersistentContext(appOwnedProfileDir)` launching a headed
  Chrome/Edge. First run shows LeetCode; the user logs in interactively; cookies persist only
  in that profile directory (owner-only permissions). The app detects login *state* only
  (cookie existence + DOM marker) and never reads/stores/transmits cookie values.
- **Alternatives considered:**
  - *Cookie paste into config (standard in unofficial tools)* — trains users to export session
    secrets into files; violates our privacy principles. Rejected.
  - *Credential form in our app* — categorically rejected (product principle).
  - *CDP attach to `--remote-debugging-port`* — poor UX (manual launch), lower-fidelity
    protocol, modern Chrome restricts debugging on default profiles. Rejected.
  - *Automating the user's default Chrome profile* — unsupported by Chrome policy; risks
    profile corruption. Rejected.
  - *Cookie-extraction libraries (rookiepy-style)* — reads secrets out of browser stores;
    unnecessary. Rejected.
- **Consequences:** One extra profile dir on disk; first-run login required by design; session
  expiry is handled as a first-class run state (`Authentication Required`).

## ADR-005: Use the system-installed Chrome/Edge (`channel` option) instead of bundled Chromium
- **Status:** Accepted ⚠ (OQ-2: verify no Playwright browser download occurs with Java + channel)
- **Context:** Bundling Chromium adds ~100 MB and a first-run download; users already have
  Chrome/Edge; driving the browser users actually use is more realistic.
- **Decision:** `setChannel("chrome")` with settings fallback to `"msedge"`; fail fast with an
  actionable message if neither is found. No Playwright browser download in the normal path.
- **Alternatives considered:** bundled Chromium (size/download), `executablePath` (fragile
  path discovery, officially discouraged by Playwright). Rejected.
- **Consequences:** Chrome or Edge becomes a documented user prerequisite (DEPLOYMENT.md §2);
  Firefox-only systems unsupported in MVP; browser version drift is the user's (accepted).

## ADR-006: Drive LeetCode through its web UI only — no direct HTTP/GraphQL calls
- **Status:** Accepted
- **Context:** Unofficial tools call LeetCode's undocumented GraphQL/REST endpoints with copied
  cookies. That requires handling session/CSRF secrets in app code, is explicitly the kind of
  scraping/interference the LeetCode Terms prohibit, and breaks silently when endpoints change.
- **Decision:** All interaction happens inside the controlled browser, mirroring a human user:
  clicks, typing, page reads. The application process opens no sockets to LeetCode. No HTTP
  client dependency for LeetCode exists in the codebase (CLAUDE.md A6).
- **Alternatives considered:** GraphQL/REST clients (rejected: ToS exposure, secret handling,
  fragility, anti-bot surface); browser-extension wrappers (rejected: distribution complexity).
- **Consequences:** Slightly slower than API calls (irrelevant at human-scale batches); DOM
  selectors become the fragile point (mitigations: ARCHITECTURE §6.3, TESTING §7).

## ADR-007: File-based storage (JSON + JSONL) — no database
- **Status:** Accepted (revisit trigger: history > ~10k records or query needs)
- **Context:** Data = one settings object + append-only journal + Markdown reports. No server
  may exist; no user-configured database allowed; inspectability is valuable for trust.
- **Decision:** `settings.json` (atomic rewrite) + `submissions.jsonl` (append-only) via
  Jackson, under the platform app-data dir (ARCHITECTURE §10).
- **Alternatives considered:**
  - *SQLite* — good queries, but native packaging friction and unused capability at MVP
    scale. Rejected for MVP; explicitly reconsider if history grows.
  - *H2/embedded* — same objections, larger footprint. Rejected.
  - *Properties files* — too weakly structured. Rejected.
- **Consequences:** Single-writer rule (orchestrator thread); "delete my data" = delete a
  folder; no migrations beyond `schemaVersion` handling.

## ADR-008: commonmark-java for Markdown parsing
- **Status:** Accepted
- **Context:** Format spec requires fence-aware sectioning (H1 inside code blocks must not
  split sections) — naive line/regex parsing is a known bug factory.
- **Decision:** Parse with commonmark-java's AST; extract metadata and fences within sections
  using tested, explicit rules (PROJECT_BRIEF §8).
- **Alternatives considered:** flexmark-java (heavier than needed), hand-rolled regex splitting
  (forbidden by CLAUDE.md A2), other parsers (no advantage).
- **Consequences:** Small dependency; CommonMark fence-nesting rules apply to input files
  (documented for users).

## ADR-009: Maven as the build tool
- **Status:** Accepted
- **Context:** First large Java project for the maintainer; needs tests, shading, formatting,
  and jpackage integration with minimal configuration.
- **Decision:** Single `pom.xml`, plugins: Surefire, Shade, Spotless, (optional) exec.
- **Alternatives considered:** Gradle (flexible but higher conceptual load — rejected), plain
  javac scripts (no dependency management — rejected).
- **Consequences:** XML verbosity; convention-over-configuration keeps most of the file empty.

## ADR-010: jpackage for installers; shaded fat-jar as fallback; no Docker ever
- **Status:** Accepted
- **Context:** Users must install with a double-click and no JVM. Distribution must work on
  Windows/macOS/Linux without cloud or containers.
- **Decision:** Primary channel: jpackage per-OS installers (exe/msi via WiX on Windows, dmg on
  macOS, deb/tar on Linux) with a jlink-trimmed runtime. Secondary: shaded fat-jar for users
  who already have a JRE. Build per OS (no cross-compilation) — CI matrix optional (ADR-022).
- **Alternatives considered:** install4j/paid packagers (cost — rejected), Docker (forbidden by
  product constraints — rejected), jar-only as primary (requires Java — demoted to fallback),
  electron-builder (not Electron — n/a).
- **Consequences:** Build-machine prerequisites (WiX, Xcode CLT) documented in DEPLOYMENT.md;
  unsigned-build warnings (ADR-015).

## ADR-011: Write-ahead JSONL submission journal
- **Status:** Accepted
- **Context:** Constraint #10 of the brief: never duplicate submissions after crashes or
  uncertain network outcomes. The submit action is irreversible.
- **Decision:** Append + fsync `INTENT_RECORDED` before the submit click; append `RESULT` after
  a definite outcome; dangling intents at startup = `INTERRUPTED` state requiring explicit user
  confirmation — never automatic resubmission (ARCHITECTURE §8.1).
- **Alternatives considered:** in-memory state only (lost on crash — rejected), DB transactions
  (no DB — ADR-007), "check submissions page before every submit" (extra selectors; used only
  in the recovery flow, not as the primary mechanism).
- **Consequences:** One fsync per submission (negligible); recovery UX must be excellent
  (Phase 8 tasks).

## ADR-012: Conservative rate-limit and confirmation defaults ⚠
- **Status:** Proposed (pending Phase 0 calibration, OQ-7)
- **Context:** LeetCode publishes no official automation rate limits; we must be polite and
  cautious without knowing thresholds. Accidental mass submission is a top user fear.
- **Proposed defaults:** min 20 s ± 20% jitter between submissions; max 50/run; stop after 3
  consecutive failures; `confirmationMode=batch` (one gate before the run); run-before-submit
  OFF by default.
- **Alternatives considered:** no delays (unfriendly risk — rejected), per-problem confirmation
  as default (too noisy — available as option), fixed delay without jitter (more robotic —
  rejected).
- **Consequences:** Slower batches (accepted: correctness over speed); values live in
  settings.json and may be tuned after manual observation; **must be re-confirmed (Accepted)
  after Phase 0**.

## ADR-013: Final report as a Markdown file
- **Status:** Accepted
- **Context:** Users live in Markdown already; the report must be shareable and diff-able with
  zero dependencies.
- **Decision:** Generate `reports/leetmd-report-<runId>.md` plus an in-app summary view built
  from the same data.
- **Alternatives considered:** HTML (richer, but no added value for MVP — rejected), CSV (poor
  for nested diagnostics — rejected), PDF (dependency-heavy — rejected).
- **Consequences:** Report generator is a pure function of manifest + journal (testable).

## ADR-014: No Spring Boot / no web framework
- **Status:** Accepted
- **Context:** The product has no HTTP surface. Adding Spring would bring an embedded server,
  auto-configuration, and startup cost for zero benefit — and misrepresents the architecture to
  learners.
- **Decision:** Plain Java SE + Swing; explicit object wiring in `app.AppWiring`.
- **Alternatives considered:** Spring Boot (rejected), Guice/DI containers (rejected, ADR-024).
- **Consequences:** The project does not practice Spring — noted for the maintainer: Spring
  learning happens elsewhere; this codebase stays framework-free.

## ADR-015: Code signing & notarization (macOS/Windows) ⚠
- **Status:** Proposed (cost/ownership decision needed before public release; OQ-8)
- **Context:** Unsigned macOS apps trigger Gatekeeper ("unidentified developer"); unsigned
  Windows exes trigger SmartScreen. Signing requires paid certificates (Apple Developer
  $99/yr; Windows OV/EV certs from a CA).
- **Decision (direction):** MVP ships unsigned with documented, honest workarounds
  (DEPLOYMENT.md §7). Before any public/university release, evaluate: Apple Developer ID +
  notarization (required for smooth macOS installs) and Windows OV signing. Owner decides on
  budget.
- **Alternatives considered:** signing from day one (cost before users exist — deferred),
  shipping only via package managers (no student-friendly channel — rejected).
- **Consequences:** Early adopters follow manual Gatekeeper/SmartScreen steps; trust is
  maintained via SHA-256 checksums on releases meanwhile.

## ADR-016: In-app auto-update — deferred
- **Status:** Proposed (deferred post-MVP)
- **Context:** Updates improve retention, but an updater is a supply-chain risk surface and
  extra cross-platform work.
- **Decision direction (if built):** read-only check of a GitHub Releases JSON manifest over
  HTTPS, open the download page in the user's browser — **never** self-download-and-execute
  silently.
- **Alternatives considered:** full auto-updater (rejected for MVP), no update story at all
  (acceptable for MVP — version shown in About box, README points to Releases).
- **Consequences:** MVP updates = re-download per DEPLOYMENT.md §6.

## ADR-017: Optional CLI mode — deferred
- **Status:** Proposed (post-MVP)
- **Context:** Power users and scripting fans may want `leetmd run file.md`. The core is
  already UI-free (thin-UI rule), so a CLI is mostly argument parsing + console progress.
- **Decision direction:** add `com.leetmd.cli` after MVP, same orchestrator, confirmation via
  explicit `--yes-i-am-sure` flag (never default-yes).
- **Alternatives considered:** CLI-first (rejected with ADR-002), both in MVP (scope control —
  rejected).
- **Consequences:** none now; keeps `run` layer free of Swing assumptions (already enforced).

## ADR-018: CAPTCHA / anti-bot challenges: stop and hand over — never bypass
- **Status:** Accepted
- **Context:** LeetCode may present challenges to automated sessions. Bypassing them would
  violate our ethics, the product brief (constraint #12), and likely the LeetCode ToS further.
- **Decision:** Detect challenge-like states (challenge iframe/checkbox/known markers —
  refined in Phase 0) → immediately pause automation, notify the user, and let the human solve
  it in the same window; resume after. No stealth plugins, no UA spoofing, no solver services.
- **Alternatives considered:** stealth/undetected-browser plugins (explicitly rejected —
  adversarial posture), retry-until-it-goes-away (harassment — rejected), abort permanently
  (user-hostile — rejected in favor of pause-and-hand-over).
- **Consequences:** Runs may pause for human help; if challenges become frequent, the tool's
  usefulness drops — an honest known limitation (PROJECT_BRIEF §13.4).

## ADR-019: SLF4J + Logback with a redaction filter
- **Status:** Accepted
- **Context:** Local rotating logs for debugging/support; absolute requirement that credentials
  never appear (NFR-01).
- **Decision:** Logback via `logback.xml`; custom redaction converter for cookie-like
  patterns; INFO default; code bodies logged only as length+hash.
- **Alternatives considered:** JUL (awkward), Log4j2 (fine but no advantage here), stdout-only
  (no support trail).
- **Consequences:** One config file; redaction tests are mandatory (TESTING §9).

## ADR-020: JUnit 5 with hand-written fakes; Mockito deferred
- **Status:** Accepted
- **Context:** Tests needed for parser, orchestrator, journal, driver (against HTML fixtures).
- **Decision:** JUnit 5 (+ parameterized tests) as the only test framework. Browser-free logic
  uses small hand-written fake implementations of our few interfaces. Add Mockito only if a
  genuine need appears (approval rule).
- **Alternatives considered:** TestNG (no benefit), Mockito upfront (dependency until proven
  needed), Selenium-only testing against real LeetCode (forbidden — TESTING §1).
- **Consequences:** Fixture HTML pages + JDK `HttpServer` for automation tests (zero new
  deps).

## ADR-021: Spotless with google-java-format
- **Status:** Accepted
- **Context:** Formatting debates waste student time; reviews should focus on logic.
- **Decision:** `mvn spotless:apply` before commits; `spotless:check` in verification.
- **Alternatives considered:** Checkstyle rulesets (config burden — optional later), no
  formatter (inconsistent diffs — rejected).
- **Consequences:** One-time reformat when adopted; do it as an isolated commit.

## ADR-022: GitHub Actions build matrix (optional) — proposed
- **Status:** Proposed (needs repository decision; not blocking MVP on the dev machine)
- **Context:** jpackage cannot cross-compile; building 3 OS installers manually is tedious.
- **Decision direction:** public or private repo; matrix of `windows-latest`, `macos-latest`,
  `ubuntu-latest` running `mvn verify` + jpackage; artifacts attached to draft releases.
- **Alternatives considered:** manual builds only (fine for MVP — current fallback), other CI
  (no advantage).
- **Consequences:** if adopted, workflow file becomes part of DEPLOYMENT.md; secrets policy:
  none needed (no credentials in CI — a design virtue).

## ADR-023: OWASP dependency-check in Phase 10
- **Status:** Accepted
- **Context:** Few dependencies, but Playwright/Jackson/Logback are supply-chain relevant.
- **Decision:** Run OWASP dependency-check (or `mvn versions:display-dependency-updates` +
  manual review if NVD feed is impractical) as part of Phase 10 and before each release;
  pin versions; upgrades are deliberate.
- **Alternatives considered:** no scanning (rejected), Snyk/proprietary SaaS (extra account —
  rejected).
- **Consequences:** occasional advisory triage work; document outcomes in TESTING.md.

## ADR-024: No dependency-injection framework; explicit composition root
- **Status:** Accepted
- **Context:** The object graph is ~15 long-lived objects; a DI container would obscure more
  than it helps for a learner.
- **Decision:** `app.AppWiring` constructs and connects everything in `main`; tests construct
  objects directly with fakes.
- **Alternatives considered:** Spring (ADR-014), Guice/Dagger (rejected).
- **Consequences:** wiring changes are compile-visible; no runtime magic.

---

## Rejected alternatives — summary table

| Alternative | Where rejected | Core reason |
|---|---|---|
| Electron / Node.js app | ADR-001, 002 | Second language, heavy runtime, packaging complexity |
| Python + PyInstaller | ADR-001 | Fragile Playwright bundling; off learning path |
| Selenium | ADR-003 | More flake, more boilerplate than Playwright |
| CDP attach / default-profile automation | ADR-004 | UX and Chrome-policy problems |
| Cookie paste / credential entry / cookie extraction | ADR-004 | Privacy principles violated |
| Direct HTTP/GraphQL to LeetCode | ADR-006 | ToS exposure, secret handling, fragility |
| SQLite/embedded DB | ADR-007 | Packaging friction, unused at scale |
| Gradle | ADR-009 | Conceptual load for first big project |
| Docker-based distribution | ADR-010 | Forbidden by product constraints |
| Paid packagers (install4j etc.) | ADR-010 | Cost |
| Spring Boot / web server | ADR-014 | No HTTP surface exists |
| Stealth/anti-detection plugins | ADR-018 | Adversarial, unethical, against brief |
| CI submission bots | out of scope | Would run unattended with secrets — against all principles |

---

## Open questions (must be investigated, not guessed)

| ID | Question | Where | Planned closure |
|---|---|---|---|
| OQ-1 | Which code-insertion strategy reliably works against LeetCode's current editor (CodeMirror generation, `insertText` vs JS API)? | ARCHITECTURE §6.2 | Phase 0 spike P0-4 |
| OQ-2 | Does Playwright Java with `channel=chrome` skip browser downloads entirely on all three OSes? What is the jar/runtime footprint? | ADR-005, TECH_STACK §3 | Phase 0 P0-1 |
| OQ-3 | How often does LeetCode present bot-checks/CAPTCHA to a headed, human-paced automation session? | ADR-018, PROJECT_BRIEF §13.4 | Phase 0 P0-5 + ongoing observation |
| OQ-4 | Exact, stable login-state markers (cookie name + DOM element) on leetcode.com? | ARCHITECTURE §7 | Phase 0 P0-2 |
| OQ-5 | Is journal-only dedupe sufficient for MVP, or is a live "already accepted?" check required? | ADR-011 / ARCHITECTURE §8.2 | Phase 8 review with owner |
| OQ-6 | LeetCode ToS interpretation for personal, human-paced browser automation — legal review/owner comfort before public distribution? (No official public submission API is known to exist; unofficial endpoints are out of policy — ADR-006.) | PROJECT_BRIEF §13.1 | Before first public release (Phase 12) |
| OQ-7 | What delay/limit values are actually appropriate? (Current numbers are proposed, not measured.) | ADR-012 | Phase 0 P0-5, then mark ADR-012 Accepted or amend |
| OQ-8 | Budget decision: Apple Developer ID + notarization, Windows code signing? | ADR-015 | Before public release (Phase 12) |

## Future decisions still requiring investigation

- Auto-update mechanism details (ADR-016) — manifest format, trust model.
- CLI mode UX (ADR-017) — flags, confirmation semantics.
- SQLite migration trigger criteria (ADR-007) — record volume threshold, query set.
- CI adoption (ADR-022) — repository visibility, artifact retention.
- Localization (i18n) — out of scope until a concrete need appears.
- Whether to bundle a browser channel beyond Chrome/Edge (e.g., Brave/Chromium) — only if users
  ask; Playwright channel support must be verified first.
