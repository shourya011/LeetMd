# ARCHITECTURE.md — LeetMd

**Document version:** 1.0 (2026-12-24)
**Scope:** Runtime architecture, component responsibilities, data flows, persistence, error
handling, security boundaries, and cross-platform considerations. Technology rationale lives in
[TECH_STACK.md](TECH_STACK.md); decision records in [DECISIONS.md](DECISIONS.md); engineering
rules enforcing this document live in [CLAUDE.md](CLAUDE.md).

---

## 1. Overview

LeetMd is a **single-process, layered desktop application**. One JVM runs the Swing UI, the
Markdown pipeline, the orchestration logic, and the Playwright automation client. The only
subprocess is the Chrome/Edge instance Playwright launches, and the only remote party it talks to
is LeetCode, reached exclusively through that browser.

Design rules that shape everything below:

- **Local-first:** no server sockets, no cloud calls, no telemetry. (The app opens no listening
  ports at all.)
- **Layered monolith:** UI / Core / Automation / Persistence, wired by a small composition root.
- **Thin UI:** all business logic lives outside Swing classes so it can be tested headlessly.
- **Write-ahead for side effects:** anything that can cause an irreversible external action
  (submission) is journaled before it happens.
- **Conservative by default:** confirmations, delays, and stop-limits are on unless the user
  explicitly changes them.

## 2. High-level architecture

```mermaid
flowchart TB
    subgraph UI["UI Layer - Swing + FlatLaf (EDT only)"]
        MW["MainWindow<br/>file picker, start/cancel"]
        PV["PreviewPanel<br/>manifest + diagnostics"]
        PR["ProgressPanel<br/>live per-problem status"]
        RV["ReportView<br/>final report"]
        ST["SettingsDialog"]
    end

    subgraph CORE["Core Layer - pure logic, no UI/browser imports"]
        PARSE["MarkdownParser<br/>commonmark AST"]
        VAL["Validator<br/>rules from PROJECT_BRIEF section 8"]
        MAN["ManifestBuilder<br/>ProblemEntry list"]
        ORCH["RunOrchestrator<br/>run state machine"]
        RL["RateLimiter + RetryPolicy"]
        RPT["ReportGenerator"]
    end

    subgraph AUTO["Automation Layer - Playwright"]
        BS["BrowserSession<br/>persistent context lifecycle"]
        AUTH["AuthManager<br/>login-state detection"]
        PG["Page Objects<br/>Login / Problem / Editor / Result"]
        SD["SubmissionDriver<br/>navigate, language, code, run, submit, poll"]
    end

    subgraph PERSIST["Persistence Layer - local files only"]
        AD["AppDirectories"]
        SET["SettingsStore<br/>settings.json"]
        JNL["SubmissionJournal<br/>submissions.jsonl"]
        LOG["Logback<br/>rolling logs + redaction filter"]
    end

    MW --> PV --> PARSE --> VAL --> MAN
    MW --> ORCH
    ORCH --> RL
    ORCH --> SD
    ORCH --> JNL
    ORCH --> RPT
    SD --> PG --> BS
    BS --> AUTH
    ORCH --> AUTH
    MW --> SET
    ORCH -.->|RunEvent| PR
    ORCH -.->|RunEvent| RV
    MW --> AD
```

### 2.1 Component responsibilities

| Component | Layer | Responsibility | Must NOT do |
|---|---|---|---|
| `MainWindow` / panels / dialogs | UI | File selection, preview, confirmations, progress, controls (pause/resume/cancel/retry), settings, report display | Contain parsing/automation logic; touch Playwright types |
| `MarkdownParser` | Core | Bytes → AST → sections → raw `ProblemEntry` list + diagnostics | Perform I/O beyond reading the given text; validate business rules |
| `Validator` | Core | Apply PROJECT_BRIEF §8 rules; emit error/warning codes; dedupe; slug/language resolution | Mutate entries; touch browser or files |
| `ManifestBuilder` | Core | Assemble final run manifest (entries + diagnostics + run metadata) | Decide policy (that's the orchestrator) |
| `RunOrchestrator` | Core | Execute manifest: pick next problem, enforce gates/limits, drive `SubmissionDriver`, update journal, emit `RunEvent`s, honor `RunControl` | Render UI; contain selector strings |
| `RateLimiter` / `RetryPolicy` | Core | Delays between submissions, backoff, consecutive-failure stop | Sleep on the EDT |
| `BrowserSession` | Automation | Launch/close/reuse persistent Chrome context; expose pages | Read or persist cookie values |
| `AuthManager` | Automation | Detect login state; report `AUTH_NEEDED`; wait for user login | Handle credentials in any way |
| Page objects | Automation | Encapsulate selectors and atomic UI actions per page region | Hold business state |
| `SubmissionDriver` | Automation | Orchestrate one problem's browser actions; read verdict text | Decide retries/delays (orchestrator's job) |
| `SettingsStore` | Persistence | Load/save `settings.json` atomically with schema version | Store secrets |
| `SubmissionJournal` | Persistence | Append-only JSONL write-ahead records; startup recovery scan | Store secrets; be written by two threads |
| `ReportGenerator` | Persistence | Final Markdown report from manifest + journal | Perform browser actions |
| `AppDirectories` | Persistence | Resolve platform-appropriate dirs; create with safe permissions | Assume a single OS path layout |
| Logback setup | Persistence | Rolling logs + redaction | Log code bodies at INFO; log credentials ever |

## 3. Module structure (package layout)

Single Maven module, package-by-layer (no multi-module build — deliberately simple):

```
src/main/java/com/leetmd/
├── app/                     # Main, AppWiring (composition root), CLI-free entry point
├── ui/                      # Swing: MainWindow, PreviewPanel, ProgressPanel,
│   │                        #        ReportView, SettingsDialog, dialogs/
├── core/
│   ├── model/               # ProblemEntry, Manifest, Diagnostic, Verdict, RunState,
│   │                        #   SubmissionState, RunConfig (records)
│   ├── parse/               # MarkdownParser, LanguageRegistry, SlugResolver
│   └── validate/            # Validator, ErrorCode/WarningCode enums
├── run/                     # RunOrchestrator, RunControl, RateLimiter, RetryPolicy,
│                            #   RunEvent + RunListener
├── automation/
│   ├── session/             # BrowserSession, AuthManager, BrowserChannel
│   ├── pages/               # LoginPage, ProblemPage, EditorPage, ResultPage
│   └── driver/              # SubmissionDriver, VerdictReader, SelectorRegistry
├── persist/                 # AppDirectories, SettingsStore, SubmissionJournal,
│                            #   ReportGenerator, JsonCodec
└── util/                    # Hashing (SHA-256), AtomicFiles, Redaction
```

**Dependency rules (enforced by review + ArchUnit-style test in Phase 10):**

- `ui` → may use `core`, `run`, `persist`, `automation` (via interfaces) — never the reverse.
- `core` → may use `model` only from other layers; **no** Swing, Playwright, or file I/O imports.
- `automation` → may use `core.model` and `persist` types read-only; no Swing.
- `persist` → no Swing, no Playwright.
- Selectors live **only** in `automation` (page objects + `SelectorRegistry`).

## 4. Data flow (end to end)

```
.md file → [parse] → entries+diagnostics → [validate] → Manifest
   → user preview + confirmation gate
   → [auth check] → per problem: navigate → language → code → (run) → journal-intent
   → submit → poll verdict → journal-result → delay/rate-limit → next problem
   → [report] Markdown file + on-screen summary
```

Two data planes:

1. **Control plane (in-process):** method calls for commands; `RunEvent` listener callbacks
   (marshalled to the EDT with `SwingUtilities.invokeLater`) for status updates.
2. **Data plane (local files):** `settings.json`, `submissions.jsonl`, `logs/`, `reports/` —
   all under the app data directory (§11).

## 5. Markdown parsing flow

Parsing is a **pure function** of file text → `ParseResult(entries, diagnostics)`. No side
effects, fully unit-testable.

```mermaid
flowchart LR
    A["Read file bytes"] --> B{"Valid UTF-8?"}
    B -->|no| X1["E-BAD-ENCODING (file-level)"]
    B -->|yes| C{"Within size and count limits?"}
    C -->|no| X2["E-TOO-LARGE / E-TOO-MANY-PROBLEMS"]
    C -->|yes| D["commonmark-java AST parse"]
    D --> E["Split at H1 headings outside code fences"]
    E --> F["Extract Key: value metadata lines"]
    F --> G["Extract first fenced block as solution"]
    G --> H["Resolve language via LanguageRegistry"]
    H --> I["Resolve slug from URL or derive from title"]
    I --> J["Validator: per-section rules"]
    J --> K["Manifest: entries + diagnostics + dedupe marks"]
```

Steps and invariants:

1. **Read** with a hard byte cap (5 MB) *before* full decode.
2. **Decode** UTF-8 strictly (BOM stripped); failure → `E-BAD-ENCODING`.
3. **Parse** with commonmark-java — never split sections with line regexes (code may contain
   `#` at line start; CLAUDE.md forbids naive splitting).
4. **Section** = content between top-level H1 nodes; preamble handled per spec.
5. **Metadata** lines are consumed as plain text from the section source (the AST is used for
   correct section boundaries; metadata/fence extraction then runs within a section with
   explicit, tested rules).
6. **Language** resolution order and alias table: PROJECT_BRIEF §8.3 (single source of truth:
   `LanguageRegistry`).
7. **Slug** resolution: URL wins; else derived, flagged `W-SLUG-DERIVED`.
8. **Validate** all rules; collect *all* diagnostics (never fail-fast per problem).
9. **Dedupe** repeated slugs → `SKIPPED_DUPLICATE` (first wins).
10. Output feeds `PreviewPanel`; browser code never sees raw parse output.

## 6. Browser automation flow

### 6.1 Session lifecycle

- `BrowserSession.launch()` → `playwright.chromium.launchPersistentContext(profileDir, opts)`
  with `channel` from settings (`chrome`, fallback `msedge`), `headless=false`.
- The context is **reused** for the whole run and across runs while the app is alive (cookies
  persist on disk in the profile directory between app launches).
- `BrowserSession.close()` on app exit; abrupt exit is safe — Playwright/Chrome handle profile
  recovery like any browser crash.
- Never points at the user's default Chrome profile (Chrome policy forbids it; ADR-004).
- If neither Chrome nor Edge is detected, fail fast with an actionable message (install Chrome,
  or change channel in settings).

### 6.2 Per-problem sequence

1. `ProblemPage.open(slug)` → `goto(leetcode.com/problems/<slug>/)`; detect 404/redirect-to-list
   → verdict `Problem Not Found`.
2. Confirm page ready (problem title element visible) with explicit timeout (default 20 s).
3. `EditorPage.selectLanguage(label)` → open language dropdown, click the label from
   `LanguageRegistry`; verify the editor language indicator changed; mismatch → retry once, then
   `FAILED_PRE_SUBMIT`.
4. `EditorPage.insertCode(code)` — strategy ladder (first that works, verified in Phase 0,
   OQ-1):
   - a) focus editor, use Playwright `insertText` (bypasses keymap interference);
   - b) keyboard typing as fallback;
   - c) last resort: `page.evaluate` against the editor's JS API (CodeMirror) — kept behind a
     single method so breakage is one-line fixable.
   - Verification: read the editor content back and compare (hash/equality) before proceeding —
     **never submit code that differs from the manifest.**
5. Optional `ResultPage.run()` when `runBeforeSubmit=true`: click Run, wait for completion
   output; on compile/runtime error → record run failure, apply per-problem policy (default:
   skip submit, continue; configurable later).
6. **Journal `INTENT_RECORDED` + fsync** (§9).
7. Confirmation gate (batch gate already satisfied in preview, or per-problem dialog).
8. `ResultPage.submit()` → click Submit.
9. `ResultPage.awaitVerdict(timeout)` → poll the result area (default 120 s) → map UI text to
   `Verdict` (§10.3) → journal `RESULT`.

### 6.3 Selector policy

- Prefer stable attributes: `data-e2e-*`, `aria-label`, role-based locators, visible text for
  buttons; CSS class chains only as last resort.
- All selectors centralized in page objects / `SelectorRegistry` — never inline in orchestrator.
- Every wait is explicit (Playwright auto-waiting + outer timeouts); no bare `sleep`.
- LeetCode's live DOM must be studied in Phase 0 (TASKS P0-2); this document does **not**
  invent selector strings.

## 7. Authentication flow

Users authenticate themselves; the application only *observes whether* a session exists.

```mermaid
sequenceDiagram
    participant U as User
    participant UI as MainWindow
    participant ORCH as RunOrchestrator
    participant AUTH as AuthManager
    participant BR as BrowserSession
    participant PAGE as LeetCode in controlled Chrome

    U->>UI: Select file, review manifest, press Start
    UI->>ORCH: start(manifest)
    ORCH->>AUTH: ensureAuthenticated()
    AUTH->>BR: launchPersistentContext(dedicated profile, channel=chrome)
    BR->>PAGE: open https://leetcode.com/
    AUTH->>PAGE: detect login state (session-cookie presence AND login DOM marker)
    alt Session valid
        AUTH-->>ORCH: AUTHENTICATED
    else Not logged in
        AUTH-->>UI: AUTH_NEEDED event
        UI->>U: Prompt: log in inside the opened window (app never sees credentials)
        loop Poll every 2s, timeout 10 min
            AUTH->>PAGE: re-detect login state
        end
        U->>PAGE: enters username/password directly on LeetCode
        AUTH-->>ORCH: AUTHENTICATED
    end
    ORCH->>ORCH: begin submission loop
```

Rules:

- **Detection** = both (a) presence of LeetCode's session cookie *as a fact of existence*
  (Playwright `context.cookies()` filtered by name — the value is checked for non-emptiness and
  immediately discarded, never stored/logged) and (b) a DOM marker for the logged-in navbar.
  Exact markers verified in Phase 0 (OQ-4).
- **Mid-run expiry:** any auth-looking failure → verdict `Authentication Required`, run pauses,
  `AuthManager` re-enters the wait loop above; resume continues with the current problem after
  re-login.
- **Never:** extract cookies to files, print them, put them in settings, or send them anywhere
  outside the browser. Never type a password ourselves — FR-07.
- The dedicated profile directory is the **only** place session material exists, protected by
  OS file permissions (created 700-equivalent on POSIX).

## 8. Submission lifecycle

```mermaid
stateDiagram-v2
    [*] --> PLANNED
    PLANNED --> SKIPPED: duplicate or policy skip
    PLANNED --> NAVIGATING: worker claims problem
    NAVIGATING --> LANGUAGE_SELECT: problem page loaded
    LANGUAGE_SELECT --> CODE_INSERTED: language set and code verified in editor
    CODE_INSERTED --> RUNNING_CODE: runBeforeSubmit enabled
    CODE_INSERTED --> INTENT_RECORDED: runBeforeSubmit disabled
    RUNNING_CODE --> INTENT_RECORDED: run finished or skipped after run failure
    INTENT_RECORDED --> SUBMITTING: journal intent flushed to disk
    SUBMITTING --> AWAITING_RESULT: submit click confirmed by UI
    SUBMITTING --> INTERRUPTED: crash or network uncertainty
    AWAITING_RESULT --> RESULT: verdict received and mapped
    AWAITING_RESULT --> RESULT: polling timeout maps to Submission Failed
    NAVIGATING --> FAILED_PRE_SUBMIT: page, language, or editor error
    FAILED_PRE_SUBMIT --> NAVIGATING: automatic retry remains
    FAILED_PRE_SUBMIT --> [*]: retries exhausted
    RESULT --> [*]
    SKIPPED --> [*]
    INTERRUPTED --> [*]: resolved only by explicit user confirmation
```

### 8.1 Write-ahead journal invariant (the core safety property)

> **Before** the submit button is clicked, a record with state `INTENT_RECORDED` must be
> appended and flushed (fsync) to `submissions.jsonl`. **After** the verdict (or a definite
> failure), a `RESULT` record for the same `(runId, slug, attempt)` is appended.

Consequences:

- **Crash between intent and result** → on next launch, recovery scan finds a dangling intent →
  the run is marked `INTERRUPTED`; the app **never auto-resubutes**. The user is shown options:
  (1) open the problem's submissions page to check manually, (2) let the app check the recent
  submissions list (read-only) and confirm whether it landed, (3) explicitly re-submit.
- **Uncertain network outcome** (submit click sent but navigation/response lost) → treated as
  `INTERRUPTED`, same path — never a blind retry (FR-15).

### 8.2 Dedupe

1. **In-run:** skip if `(slug, codeSha256)` already reached `RESULT:Accepted` in this run.
2. **Cross-run (MVP):** skip if journal shows the same `(slug, codeSha256)` with verdict
   `Accepted` within the last 30 days (configurable; shown as `SKIPPED_ALREADY_ACCEPTED` in
   preview). *Open question OQ-5: confirm journal-only check is acceptable for MVP vs. live
   check.*
3. **Never** dedupe on title alone (derived-slug risk).

### 8.3 Rate limiting and stop conditions

| Control | Default | Notes |
|---|---|---|
| Min delay between submissions | 20 s ± 20% jitter | ADR-012 (proposed — calibrate in Phase 0) |
| Max submissions per run | 50 | Hard stop, user can start another run |
| Max consecutive failures | 3 | Run auto-pauses with summary |
| Transient-error retries | 2 (backoff 5 s, 15 s) | Navigation/network/timeouts only |
| Poll interval for verdict | 1.5 s | With 120 s overall timeout |
| Auth wait timeout | 10 min | Then run aborts cleanly with status |

All values live in `settings.json` and are shown in the preview before confirmation.

## 9. Error-handling strategy

**Principles:** fail explicitly, never swallow; classify before acting; keep the run alive for
per-problem errors, abort only for file/session-level failures; every error shown to the user
has a code + message + suggested action.

### 9.1 Exception taxonomy

| Exception (checked hierarchy root: `LeetMdException`) | Raised by | Orchestrator action |
|---|---|---|
| `InputRejectedException` (file-level) | parse | Abort before preview; show diagnostics |
| `ValidationException` (per-problem) | validate | Exclude problem; continue with others |
| `BrowserLaunchException` | session | Abort run; dialog: install/change browser |
| `AuthRequiredException` | auth | Pause run; wait for login; resume |
| `ProblemNotFoundException` | driver | Record verdict `Problem Not Found`; continue |
| `PageInteractionException` (selector/timeout/pre-submit) | driver | Retry ≤2 → mark `FAILED_PRE_SUBMIT`; count toward stop limit |
| `SubmitUncertainException` | driver | Journal `INTERRUPTED`; pause; user confirmation path |
| `JudgeTimeoutException` | driver | Verdict `Submission Failed` (note: no result within timeout) |
| `PersistenceException` | persist | If journal write fails **before** submit → abort submit (safety first); otherwise pause run |
| `UnexpectedException` | anywhere | Global handler: log ERROR with redaction, mark problem `Unknown Error`, continue if safe |

### 9.2 Run-level behavior

- `RunControl` states: `RUNNING`, `PAUSING` (finishes current atomic step), `PAUSED`,
  `CANCEL_REQUESTED` (stops between problems; in-flight problem completes or is marked
  interrupted), `STOPPED`, `FAILED`.
- Pause points are checked **between** pipeline steps and **never** between journal-intent and
  submit-click (that pair is atomic by design).
- All user-facing failures end with: what happened, what was recorded, what to do next.

### 9.3 Verdict mapping

Read the judge result text from the page and map:

| UI text (case-insensitive, trimmed) | Verdict |
|---|---|
| `Accepted` | `Accepted` |
| `Wrong Answer` | `Wrong Answer` |
| `Time Limit Exceeded` | `Time Limit Exceeded` |
| `Memory Limit Exceeded` | `Memory Limit Exceeded` |
| `Runtime Error` | `Runtime Error` |
| `Compilation Error` | `Compilation Error` |
| `Submission Failed` | `Submission Failed` |
| page shows login/redirect-to-login | `Authentication Required` |
| problem 404 / not found | `Problem Not Found` |
| anything else / unparsable after timeout | `Unknown Error` (raw text preserved in journal) |

Mapping table is unit-tested with fixture strings, including near-miss variants ("Time Limit
Exceeded\*"-style decorations stripped).

## 10. Local persistence

### 10.1 Directories (resolved by `AppDirectories`)

| Purpose | Windows | macOS | Linux |
|---|---|---|---|
| App data (settings, journal) | `%APPDATA%\LeetMd\` | `~/Library/Application Support/LeetMd/` | `$XDG_DATA_HOME/leetmd/` or `~/.local/share/leetmd/` |
| Browser profile | `%LOCALAPPDATA%\LeetMd\browser-profile\` | `~/Library/Application Support/LeetMd/browser-profile/` | `~/.local/share/leetmd/browser-profile/` |
| Logs | `<appdata>\logs\` | same pattern | same pattern |
| Reports | `<appdata>\reports\` (user-overridable) | same | same |

POSIX directories created with owner-only permissions (0700). The journal never contains
secrets, so permissions are defense-in-depth, not the sole control.

### 10.2 Files and schemas

**`settings.json`** (atomic write: temp file + `ATOMIC_MOVE`):

```json
{
  "schemaVersion": 1,
  "browser": { "channel": "chrome", "headless": false },
  "submission": {
    "runBeforeSubmit": false,
    "confirmationMode": "batch",
    "minDelaySeconds": 20,
    "maxPerRun": 50,
    "maxConsecutiveFailures": 3
  },
  "retry": { "maxAttempts": 2, "backoffSeconds": 5 },
  "verdictTimeoutSeconds": 120,
  "dedupeWindowDays": 30,
  "logging": { "level": "INFO" }
}
```

Unknown fields are preserved on rewrite (forward compatibility); unknown `schemaVersion` →
back up file and start fresh with defaults + user notice.

**`submissions.jsonl`** — append-only, one JSON object per line, written by the orchestrator
thread only:

```json
{"ts":"2026-12-24T10:00:00Z","runId":"r-20261224-100000","slug":"two-sum","lang":"java","codeSha256":"ab12…","attempt":1,"state":"INTENT_RECORDED"}
{"ts":"2026-12-24T10:00:29Z","runId":"r-20261224-100000","slug":"two-sum","lang":"java","codeSha256":"ab12…","attempt":1,"state":"RESULT","verdict":"Accepted","durationMs":8421}
```

States: `INTENT_RECORDED`, `RESULT`. Recovery logic derives everything else (dangling intent =
interrupted). Records also carry `runId`, `sourceFile` (path as given by user), and optional
`note` — never code bodies (code is identified by hash + length only).

**`reports/leetmd-report-<runId>.md`** — final Markdown report: run metadata, settings used,
per-problem table (title, slug, language, verdict, duration, attempts, diagnostics), skipped
items, and an explicit "interrupted/needs attention" section when applicable.

### 10.3 Write discipline

- Small-file writes: temp + `Files.move(..., ATOMIC_MOVE)` with fsync fallback to plain move
  where atomicity is unsupported (documented).
- Journal: `FileChannel` append + `force(true)` after each record (records are tiny; the cost
  is negligible next to a network submission).

## 11. Logging architecture

- **Facade:** SLF4J; **implementation:** Logback via `logback.xml` in resources.
- **Sinks:** rolling file (`logs/leetmd.log`, 10 MB × 5) always; console when run from IDE.
- **Levels:** INFO default; DEBUG for selector/parsing detail (`--debug` flag or settings).
- **Redaction:** custom `PatternLayout` converter + message pre-processor masking:
  - `LEETCODE_SESSION=…`, `csrftoken=…`, `sessionid=…`, `Authorization: …` patterns;
  - anything looking like a cookie header; profile-directory internals are never logged.
- **Content policy:** code bodies are logged only as `codeLen` + `codeSha256`; file *paths* are
  fine; `.md` *contents* only at DEBUG and never in reports beyond derived metadata.
- **Lifecycle events** (INFO): run started/paused/resumed/cancelled, per-problem transitions,
  verdicts, journal recovery findings.
- A dedicated test asserts that a run driven with fixture credentials-in-page HTML produces log
  output containing none of those strings (TESTING.md §9).

## 12. Security boundaries

| # | Boundary | Trust | Controls |
|---|---|---|---|
| B1 | `.md` input file | **Untrusted** | Size cap (5 MB), strict UTF-8, problem-count cap, CommonMark-validated structure, code treated as opaque text (never executed locally), metadata never used as paths/commands, all diagnostics surfaced before run |
| B2 | LeetCode web UI content | **Untrusted** | Read as text only; verdict strings sanitized; no `page.evaluate` of remote content into app logic; no download of page resources into app dirs |
| B3 | Session material (cookies) | **Secret — user's** | Lives only in browser profile dir (0700); app checks existence only; never logged, persisted, or transmitted by app code; profile dir excluded from reports/backups guidance |
| B4 | Credentials (password) | **Never ours** | Out of scope by design; typed by user on LeetCode's own page; FR-07 + tests |
| B5 | Local files (settings/journal/logs) | Sensitive-ish | No secrets inside; redaction filter; owner-only dirs on POSIX; reports contain metadata only |
| B6 | Distribution channel | Must be trustworthy | SHA-256 checksums, HTTPS-only releases, optional signing (ADR-015), reproducible build commands (DEPLOYMENT.md) |
| B7 | Dependencies | Third-party | Minimal budget (TECH_STACK §12), pinned versions, optional OWASP dependency-check in Phase 10 |

**Safety rails against accidental submission (cross-cutting):** batch confirmation in preview is
mandatory in `confirmationMode=batch`; per-problem dialogs in `each` mode; journal-intent
invariant; in-run dedupe; rate limits; CAPTCHA/bot-check detection → stop and hand to user
(FR-23, ADR-018 — no bypass, no stealth plugins).

## 13. Concurrency model

| Thread | Role |
|---|---|
| **EDT** | All Swing; never blocks > a few ms; no network/disk waits |
| **Worker (single)** | `RunOrchestrator` loop: parse already done on background before run; one problem at a time (submissions are inherently sequential — also our rate-limit backbone) |
| **Playwright internal** | Its own dispatcher threads; accessed only from the worker via synchronous Java API calls |
| **Logback** | Async appender optional; default synchronous is fine at this volume |

- UI → worker: commands through `RunControl` (volatile state + interruptible waits).
- Worker → UI: `RunListener.onEvent(RunEvent)` wrapped in `SwingUtilities.invokeLater`.
- Single-writer rule: only the worker touches the journal during a run (startup recovery scan
  runs before the worker starts).
- No daemon timers, no background polling when idle — the app is quiet when not running
  (NFR-03).

## 14. Cross-platform considerations

| Concern | Approach |
|---|---|
| Path separators / home dirs | Only `java.nio.Path` + `AppDirectories`; no hardcoded separators |
| Line endings | CommonMark parser handles CRLF/LF; report writer uses `\n` (renders fine everywhere) |
| Browser channel | Try configured channel → fallback `msedge` → actionable error dialog with per-OS install hint |
| Display / GUI | Requires a graphical session; headless Linux servers unsupported (documented) |
| Long paths (Windows) | Avoid deep nesting under profile dir; use `\\?\`-safe APIs where needed |
| Unicode titles/filenames | UTF-8 end-to-end; normalize NFC for display |
| macOS specifics | App runs as an "agent" (no Dock bounce issues); Gatekeeper for unsigned builds documented; profile under Application Support |
| Linux specifics | `.deb`/`.tar.gz`; Wayland/X11 both fine for Swing |
| Packaging | jpackage per OS, no cross-compilation (DEPLOYMENT.md §5); CI matrix optional (ADR-022) |
| Time zones | Journal timestamps in UTC (ISO-8601); UI shows local time |

## 15. How components communicate (summary)

- **Synchronous calls** down the stack: UI → orchestrator (`start/pause/resume/cancel`),
  orchestrator → driver/session (`execute(problem)`), driver → page objects.
- **Event callbacks** up the stack: orchestrator → `RunListener` (UI + report accumulator).
- **Shared records** (immutable): `ProblemEntry`, `Manifest`, `Diagnostic`, `Verdict`,
  `RunConfig` — passed by value, no shared mutable state across threads except `RunControl`.
- **No message buses, no reflection magic, no DI framework** — `AppWiring` constructs objects
  explicitly in `main` (easy to read, easy to debug; ADR-024).
