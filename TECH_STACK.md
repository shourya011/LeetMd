# TECH_STACK.md — LeetMd

**Document version:** 1.0 (2026-12-24)
**Scope:** Technology selection for LeetMd. Rationale, alternatives, and trade-offs. The chosen
architecture that uses these technologies is described in [ARCHITECTURE.md](ARCHITECTURE.md);
the decisions are recorded as ADRs in [DECISIONS.md](DECISIONS.md).

**Selection summary**

| Concern | Selected | Key rationale | ADR |
|---|---|---|---|
| Programming language | **Java 17 (LTS)** | Single language; matches maintainer's learning path; mature ecosystem | ADR-001 |
| Application type | **Desktop app (Swing + FlatLaf)** | Simplest UX for file-pick → confirm → run workflow; no server | ADR-002 |
| Browser automation | **Playwright for Java** | Auto-waiting, page-object model, first-class persistent contexts | ADR-003 |
| Browser & session | **System Chrome/Edge, dedicated persistent profile** | No bundled browser download; user logs in interactively; cookies never leave the profile | ADR-004, ADR-005 |
| Markdown parsing | **commonmark-java** | Spec-compliant CommonMark AST (needed for fence-aware sectioning) | ADR-008 |
| JSON handling | **Jackson (databind)** | De-facto Java standard; used for settings, journal, manifest | ADR-007 |
| Local storage | **JSON + JSONL files, atomic writes** | No database server; human-inspectable; crash-safe journal | ADR-007, ADR-011 |
| Logging | **SLF4J + Logback** | Rolling local files, level control, custom redaction filter | ADR-019 |
| Build tool | **Maven** | Predictable, beginner-friendly, huge ecosystem | ADR-009 |
| Testing | **JUnit 5** + local HTML fixtures | Standard; fixture-based automation tests never touch real LeetCode | ADR-020 |
| Packaging | **jpackage** (+ shaded fat-jar fallback) | Official JDK tool; bundled runtime; installers per OS | ADR-010 |
| Formatting | **Spotless (google-java-format)** | One command, zero bikeshedding | ADR-021 |
| CI (optional) | **GitHub Actions** | Per-OS build matrix; free for public repos | ADR-022 |

---

## 1. Programming language — Java 17 (LTS)

- **Why selected:** The project is being built by a third-year B.Tech IT student learning Java
  and backend development. A single-language codebase removes context-switching, keeps the
  dependency surface small, and makes the project double as Java practice. Java 17 is the
  current long-term-support baseline that `jpackage` and modern tooling fully support.
- **Problem it solves:** Everything — parser, automation glue, UI, packaging — in one coherent
  ecosystem with one build file.
- **Alternatives considered:**
  - *Node.js/TypeScript* — excellent Playwright ergonomics, but requires the user (or a bundler
    chain) to handle a runtime; packaging single-file Node binaries with Playwright's driver is
    brittle; introduces a second language for the maintainer. Rejected (ADR-001).
  - *Python* — easy, but PyInstaller + Playwright driver bundling is fragile, and it is not the
    language the maintainer is trying to learn. Rejected (ADR-001).
  - *C#/.NET* — capable, but not the maintainer's stack; publishing single-file apps with
    Playwright has its own quirks. Rejected (ADR-001).
- **Advantages:** Strong typing, mature tooling, jpackage support, records/pattern matching make
  data modeling clean, huge Stack Overflow coverage.
- **Disadvantages:** Larger binaries (~80–120 MB installers with bundled JRE); slower startup
  than native binaries (acceptable — target < 3 s); Swing is dated visually (mitigated by
  FlatLaf).

## 2. Desktop application framework — Swing + FlatLaf

- **Why selected:** Swing ships inside the JDK (zero extra runtime), is stable across Windows/
  macOS/Linux, and provides file choosers, tables, progress bars, and dialogs out of the box —
  everything the workflow needs. FlatLaf (one small dependency) gives a modern look without
  rewriting UI code.
- **Problem it solves:** The core UX is "pick file → review table → press Start → watch
  progress → read report." That is a form + table + buttons, which Swing handles directly.
- **Alternatives considered:**
  - *JavaFX* — nicer styling, but adds module/fxpackaging complexity to jpackage builds and is
    an extra learning burden. Rejected for MVP (ADR-002); revisitable.
  - *Electron* — polished, but drags in a Node toolchain, ~200 MB binaries, and a second
    language. Rejected (ADR-002).
  - *Local web UI served by the app* — requires running an HTTP server and adds a frontend
    stack for no real gain here. Rejected (ADR-002).
  - *CLI only* — simplest, but file selection, preview tables, and progress are awkward for the
    target "beginner-friendly" audience; a CLI mode is deferred (ADR-017).
- **Advantages:** Zero new runtime dependencies; mature; testable headlessly for logic (UI kept
  thin — see ARCHITECTURE.md §2).
- **Disadvantages:** Visually dated without FlatLaf; EDT threading rules must be respected
  (documented in CLAUDE.md); limited styling compared to web UIs.

## 3. Browser automation — Playwright for Java

- **Why selected:** Playwright provides automatic waiting, resilient selectors (role/text/css),
  explicit timeouts, `launchPersistentContext` for real logged-in sessions, and first-class
  support for branded Chrome/Edge via the `channel` option. Its page-object pattern fits our
  automation flow, and it is actively maintained by Microsoft with official Java bindings.
- **Problem it solves:** Driving a real browser to log in (user), navigate, select language,
  insert code, run, submit, and read verdicts — reliably, with cross-platform support.
- **Alternatives considered:**
  - *Selenium WebDriver* — viable and familiar, but requires explicit waits everywhere, has
    clunkier element interaction, and driver management (even with Selenium Manager) adds
    moving parts. Playwright's auto-waiting reduces flake significantly for a beginner.
    Rejected (ADR-003).
  - *Raw Chrome DevTools Protocol* — maximum control, minimum safety net; you re-implement
    waiting, retry, and navigation yourself. Rejected (ADR-003).
  - *Puppeteer (Node)* — imposes a Node runtime. Rejected (ADR-003).
- **Advantages:** Persistent context = local session reuse; headed mode keeps the user in
  control; trace/screenshot debugging aids selector work; fixture-based tests are
  straightforward.
- **Disadvantages:** Playwright prefers its bundled Chromium (we use `channel: "chrome"` —
  expected to avoid browser downloads, to be **verified in Phase 0**, OQ-2); driving a
  third-party site remains inherently fragile (see PROJECT_BRIEF §13.2).
- **Version policy:** pin an exact Playwright version in `pom.xml`; upgrades are deliberate,
  tested against fixtures, and recorded in DECISIONS.md.

## 4. Browser & session management — system Chrome/Edge with a dedicated profile

- **Why selected:** `launchPersistentContext(userDataDir, channel="chrome")` launches the
  user's *installed* Chrome into a **separate, app-owned profile directory**. The user logs in
  to LeetCode themselves in that window; cookies live only in that directory; Playwright keeps
  full automation control. Chrome explicitly does **not** support automating the user's default
  profile, so a dedicated profile is also the technically correct choice.
- **Problem it solves:** Persistent authenticated sessions across runs without ever touching a
  password or copying a cookie, while avoiding a ~100 MB bundled-browser download.
- **Alternatives considered:**
  - *Bundled Chromium download* — larger installs, extra first-run download, version drift from
    what users actually use. Rejected (ADR-005).
  - *User's default Chrome profile* — unsupported by Chrome policy; risks profile corruption
    and conflicts with running Chrome. Rejected (ADR-004).
  - *`connectOverCDP` to a manually launched Chrome with `--remote-debugging-port`* — poor
    beginner UX, lower-fidelity protocol, debugging-port restrictions on modern Chrome.
    Rejected (ADR-004).
  - *Cookie paste into config (common in unofficial tools)* — users must export session
    cookies; secrets sit in files; directly contradicts our privacy principles. Rejected
    (ADR-004).
  - *Headless* — hides what is happening and is more likely to trip bot checks; sessions are
    interactive anyway. Rejected for MVP (headed only).
- **Advantages:** Privacy-clean, resilient, uses the browser users already trust.
- **Disadvantages:** Requires Chrome or Edge installed (documented prerequisite); first run
  requires an interactive login (by design).

## 5. Markdown parsing — commonmark-java

- **Why selected:** The format spec (PROJECT_BRIEF §8) requires **fence-aware** document
  structure: H1 headings inside code blocks must not start new sections. commonmark-java builds
  a proper CommonMark AST, has zero transitive drama, and is a small, focused library.
- **Problem it solves:** Correct sectioning, fence extraction, and info-string handling.
- **Alternatives considered:**
  - *flexmark-java* — richer feature set (GFM extensions) we do not need; heavier API surface.
    Rejected (ADR-008).
  - *Hand-rolled line/regex parsing* — tempting, but exactly the kind of parser that breaks on
    real-world files (nested fences, `#` in code, CRLF). Rejected by policy (ADR-008,
    CLAUDE.md).
  - *CommonMark spec note:* users needing a literal ` ``` ` inside code must use a longer
    fence (```` ```` ````) — documented in the format spec, standard CommonMark behavior.
- **Advantages:** Spec-compliant, small, testable, pure Java.
- **Disadvantages:** No GFM extras (tables etc.) — irrelevant; our metadata lines are
  deliberately plain `Key: value` lines parsed *outside* the AST's concern.

## 6. Local storage — JSON / JSONL files with Jackson

- **Why selected:** The data is small and simple: settings (one object), the submission journal
  (append-only JSON Lines), and reports (Markdown). Plain files are inspectable with any editor,
  trivially backed up, and require no server or native library. Jackson serializes them safely.
- **Problem it solves:** Durable settings + crash-safe submission history + no database.
- **Alternatives considered:**
  - *SQLite* — better querying for large history, but adds a native dependency (packaging
    friction) and is unnecessary at MVP scale. Rejected for MVP, explicitly revisitable
    (ADR-007).
  - *java.util.Properties* — no structure for nested settings/journal records. Rejected.
  - *H2/embedded DB* — same objection as SQLite plus larger footprint. Rejected.
- **Crash-safety pattern:** journal records are appended and flushed **before** the submit click
  (write-ahead intent), then updated after the verdict (ADR-011). Writes of small files use
  write-temp-then-atomic-move.
- **Advantages:** Zero infra, human-readable, easy to test, easy to delete ("clear my data" =
  delete a folder).
- **Disadvantages:** No ad-hoc queries (fine at this scale); concurrent writers are a non-issue
  (single process — enforced by design).

## 7. Logging — SLF4J + Logback

- **Why selected:** The Java standard. Logback gives rolling file appenders, levels, and
  pattern layouts out of the box, plus a clean way to plug in a **credential-redaction filter**
  (NFR-01).
- **Problem it solves:** Local, rotating operational logs for support and debugging without
  leaking sensitive data.
- **Alternatives considered:** `java.util.logging` (awkward config), Log4j2 (fine, but Logback
  is the simpler default with Spring-less apps), log files hand-written (reinvents wheels).
- **Configuration:** `src/main/resources/logback.xml` — rolling file `logs/leetmd.log`
  (10 MB × 5 files) under the app data dir; console appender in development; INFO default,
  DEBUG via settings or `--debug`.
- **Advantages:** Ubiquitous, well documented, filter API for redaction.
- **Disadvantages:** XML config is verbose (kept to one small file).

## 8. Build — Maven

- **Why selected:** One `pom.xml`, convention over configuration, the most beginner tutorials
  exist for it, and first-class support for Shade (fat jar), Surefire (tests), Spotless, and
  jpackage integration.
- **Alternatives considered:** Gradle (more flexible, but Groovy/Kotlin DSL and build-cache
  concepts add cognitive load for a first large project — rejected, ADR-009); plain `javac`
  scripts (no dependency management — rejected).
- **Advantages:** Reproducible `mvn verify`; huge plugin ecosystem; CI-friendly.
- **Disadvantages:** XML verbosity; slower than Gradle daemons for incremental builds
  (irrelevant at this project size).

## 9. Testing — JUnit 5 (+ fixture HTTP server)

- **Why selected:** The ecosystem standard; parameterized tests fit the language-matrix and
  malformed-input tables perfectly.
- **Fixture strategy for browser tests:** tests serve local HTML pages that mimic the LeetCode
  problem UI via the JDK's built-in `com.sun.net.httpserver` (zero extra dependency) and point
  Playwright at `http://localhost:<port>`. **No test ever contacts leetcode.com and no test ever
  uses real credentials** (TESTING.md).
- **Alternatives considered:** TestNG (no advantage here), Mockito (deferred: hand-written fakes
  cover our few interfaces — fewer deps; add only if a real need appears, ADR-020),
  Selenium Grid (unnecessary).
- **Advantages:** Fast, deterministic, runs offline, safe for CI.
- **Disadvantages:** Fixture HTML must be updated when LeetCode's UI changes — that is exactly
  what the manual regression checklist (TESTING.md §12) complements.

## 10. Packaging — jpackage (+ shaded fat-jar fallback)

- **Why selected:** `jpackage` ships with the JDK, bundles a trimmed Java runtime via `jlink`,
  and produces native installers: `exe`/`msi` (Windows, requires WiX 3.x on the build
  machine), `dmg`/`pkg` (macOS, Xcode command-line tools for icons/signing), `deb`/`rpm`
  (Linux), plus `app-image` everywhere with no extra tools. Users never install Java.
- **Problem it solves:** "Download an installer, double-click, done" on all three OSes.
- **Alternatives considered:**
  - *electron-builder* — irrelevant (not Electron); noted for completeness.
  - *install4j / custom paid packagers* — cost money (rejected, ADR-010).
  - *Fat jar only (java -jar)* — keeps as a **fallback** for power users who already have a
    JRE; requires Java installed, so not the primary channel (ADR-010).
  - *Docker* — forbidden by product constraints (ADR-010).
- **Constraint (verified):** jpackage **cannot cross-compile** — each OS package must be built
  on that OS (GitHub Actions matrix, ADR-022).
- **Advantages:** Official tool, no runtime for users, per-user installs supported.
- **Disadvantages:** Build-machine prerequisites (WiX, Xcode CLT); unsigned macOS/Windows
  warnings (DEPLOYMENT.md §7); installers ~80–120 MB.

## 11. Development tooling

| Tool | Purpose | Notes |
|---|---|---|
| **Git** | Version control | Conventions in CLAUDE.md §7 |
| **Spotless + google-java-format** | Formatting | `mvn spotless:apply`; ADR-021 |
| **Maven Surefire** | Unit/integration tests | `mvn test` |
| **Maven Shade** | Fat-jar fallback artifact | ADR-010 |
| **IntelliJ IDEA Community (suggested)** | IDE | Free; any IDE works |
| **GitHub Actions (optional)** | CI + per-OS installer builds | ADR-022 |
| **OWASP dependency-check (optional)** | Dependency vulnerability scan | Phase 10; ADR-023 |

## 12. Dependencies: explicit non-usage

To keep the project lean and auditable, the following are **not** used, with reasons:

| Not used | Why |
|---|---|
| Spring Boot / any web framework | No server exists in this product (ADR-014) |
| Docker / containers | Forbidden by product constraints; adds user prerequisites |
| Any database (server or embedded) | File storage suffices (ADR-007) |
| HTTP clients calling LeetCode (OkHttp, Apache HttpClient, …) | All interaction goes through the browser UI (ADR-006) |
| Cookie/credential extraction libraries | Would touch session secrets (ADR-004) |
| Electron, Node.js, Python runtimes | Second language / heavy runtime (ADR-001, ADR-002) |
| Selenium | Superseded by Playwright choice (ADR-003) |
| CAPTCHA-solving or stealth/anti-detection plugins | Violates FR-23 and product ethics (ADR-018) |
| Telemetry/analytics of any kind | Privacy-first principle |

**Dependency budget (MVP):** runtime deps = Playwright, commonmark-java, Jackson, FlatLaf,
SLF4J+Logback (transitively: slf4j-api). Test deps = JUnit 5. Anything new requires approval
per CLAUDE.md §9.

## 13. Development vs. distribution (summary)

| Aspect | Development | Distribution |
|---|---|---|
| Runtime | JDK 17+ on dev machine | Bundled via jlink inside installer |
| Browser | Local Chrome/Edge | Same — user prerequisite |
| Run | `mvn compile exec:java` or IDE | Installed app shortcut |
| Tests | `mvn test` (offline fixtures) | N/A |
| Packages | — | jpackage per OS (DEPLOYMENT.md §5) |

Full build/install/update instructions live in [DEPLOYMENT.md](DEPLOYMENT.md).
