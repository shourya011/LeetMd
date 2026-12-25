# PROJECT_BRIEF.md — LeetMd

**Project:** LeetMd — a local-first, Markdown-driven LeetCode solution submission assistant
**Document version:** 1.0 (2026-12-24)
**Status:** Documentation phase — no implementation exists yet.

> Companion documents: [TECH_STACK.md](TECH_STACK.md) · [ARCHITECTURE.md](ARCHITECTURE.md) ·
> [CLAUDE.md](CLAUDE.md) · [DECISIONS.md](DECISIONS.md) · [TASKS.md](TASKS.md) ·
> [TESTING.md](TESTING.md) · [DEPLOYMENT.md](DEPLOYMENT.md)

---

## 1. Introduction

LeetMd is a desktop utility that runs entirely on the user's own computer. It reads a Markdown
file containing LeetCode problem names, programming languages, and solution code; validates the
content; and then drives a user-controlled browser session to navigate each problem, select the
language, insert the code, and submit — eliminating the repetitive manual work of copying and
pasting solutions one by one.

There is no website, no account system, no cloud backend, and no database server. Users download
an installer, run it locally, and keep full control of their LeetCode credentials at all times.

## 2. Problem statement

Students and competitive programmers routinely accumulate solutions to many LeetCode problems in
notes or Markdown files. Submitting them to LeetCode means, for each problem: opening the site,
finding the problem, selecting the language, pasting the code, clicking submit, waiting for the
verdict, and repeating. For batches of 10–50 solutions this is tedious and error-prone.

Existing alternatives have serious drawbacks:

- **Manual submission** is slow and repetitive.
- **Unofficial HTTP/GraphQL bots** require users to copy session cookies into files or CI
  secrets, operate against LeetCode's undocumented endpoints, and frequently violate LeetCode's
  Terms of Service (which prohibit scraping and interfering with the service).
- **Cloud-based submission services** require handing credentials to a third party — unacceptable
  from a privacy standpoint.

What is missing is a tool that automates the *mechanical* steps while keeping the *human* in
control of authentication and authorization, and that runs entirely under the user's control.

## 3. Product vision

Guiding principles (in priority order):

1. **Local-first** — the application, automation engine, and all data run and live on the user's
   machine.
2. **Privacy-first** — the software must never request, capture, store, or transmit a user's
   LeetCode password or session tokens. Authentication happens interactively, directly on
   LeetCode, inside a browser window the user controls.
3. **No mandatory account creation** with us; no cloud infrastructure; no mandatory Docker; no
   API keys; no paid services.
4. **Beginner-friendly** — install, launch, pick a file, review, confirm, done.
5. **Cross-platform** — Windows, macOS, and Linux wherever reasonably possible.
6. **Fast and resource-efficient** — no background daemons, minimal memory, reused sessions.
7. **Maintainable and extensible** — a codebase a student developer can understand and extend.
8. **Production-minded security and error handling** — explicit confirmations, safe logging,
   graceful failure, no silent submissions.

**Non-claim:** LeetMd is an independent, unofficial tool. It is **not** endorsed, supported, or
affiliated with LeetCode, and it makes no guarantee that LeetCode's UI will remain compatible
(see §13 Known limitations).

## 4. Goals and non-goals

### 4.1 Goals

- G1 — Parse and validate a documented Markdown format containing multiple problems and solutions.
- G2 — Automate problem navigation, language selection, code entry, and submission through a real
  browser using the user's own LeetCode session.
- G3 — Never handle a LeetCode password or export session cookies.
- G4 — Provide clear status for every operation: preview, per-problem progress, pause / resume /
  cancel / retry, and a final report.
- G5 — Prevent accidental and duplicate submissions (confirmation gates, journaling, dedupe).
- G6 — Package as a downloadable installer/executable for Windows, macOS, and Linux with no
  runtime dependencies beyond a locally installed Chrome or Edge browser.
- G7 — Stay simple enough that a third-year B.Tech student can build, debug, and maintain it.

### 4.2 Non-goals

- NG1 — No website, no user accounts, no server-side components of any kind.
- NG2 — No collection of LeetCode credentials, ever, in any form (including "just for login").
- NG3 — No bypassing of CAPTCHA, bot checks, or any access-control mechanism.
- NG4 — No direct calls to LeetCode's undocumented HTTP/GraphQL endpoints (browser UI only —
  see DECISIONS.md ADR-006).
- NG5 — No AI-based solution generation; the user supplies all code.
- NG6 — No scraping of problem statements, statistics, or other LeetCode content.
- NG7 — No multi-account management, scheduling/daemon mode, or contest automation in the MVP.
- NG8 — No Docker requirement, no external database, no message queue, no microservices.

## 5. Target users

| Persona | Description |
|---|---|
| **Primary: student solver** | A student (e.g., B.Tech IT, 3rd year) who keeps solutions in Markdown notes and wants to submit batches quickly and safely. Comfortable with installing a desktop app; not necessarily a programmer. |
| **Secondary: study-group friend** | A peer who receives the installer from a friend and follows a short install guide. Needs first-run experience to be self-explanatory. |
| **Tertiary: the student developer** | The maintainer. The architecture must be legible to them (see §9 and CLAUDE.md). |

Users are assumed to already have a LeetCode account and to use Google Chrome or Microsoft Edge.

## 6. Core features

1. **Markdown import** — select a `.md` file; parse per the format in §8.
2. **Validation & preview** — errors/warnings listed per problem; nothing runs until the user
   reviews the manifest.
3. **Browser session** — launches a real Chrome/Edge window under a *dedicated local profile*
   (not the user's daily profile). The user logs into LeetCode themselves; the session persists
   locally between runs.
4. **Automated submission pipeline** — per problem: navigate → verify problem page → select
   language → insert code → (optional) Run → Submit → wait for verdict.
5. **Execution policies** — run-before-submit on/off; batch confirmation vs. per-problem
   confirmation; delay between submissions; max submissions per run; stop-after-consecutive-failures.
6. **Run control** — pause, resume, cancel, retry (automatic for transient errors, prompted for
   auth/validation errors).
7. **Result capture** — verdict per problem from the fixed result set (§7), recorded durably.
8. **Duplicate protection** — in-run dedupe, write-ahead journal before every submit, recovery
   handling for interrupted submissions.
9. **Final report** — Markdown report file plus on-screen summary.
10. **Settings** — persisted locally as JSON; safe defaults that favor caution.

## 7. User journey

1. User downloads and installs LeetMd (see DEPLOYMENT.md).
2. User launches the application.
3. User selects a `.md` file containing LeetCode questions and solutions.
4. The application parses the Markdown file.
5. It identifies each problem and its associated solution.
6. It detects the programming language (metadata and/or code-fence info string).
7. It validates the extracted information and shows a preview manifest (errors, warnings,
   derived slugs, duplicate handling).
8. User confirms; the application opens (or reuses) its dedicated browser session.
9. If the user is not logged in to LeetCode, they authenticate directly on LeetCode in that
   window. The application waits and polls for login — it never sees the password.
10. The application navigates to the corresponding problem.
11. It selects the correct programming language.
12. It enters the solution into the editor.
13. Optionally runs the solution first, per user settings.
14. Submits the solution — only after the configured confirmation gate is satisfied.
15. Waits for the submission result (with timeout).
16. Records the result in the local journal.
17. Continues with the next problem according to the configured execution policy (delays,
    failure limits, pause/cancel state).
18. Generates a final report (Markdown file + summary view).

**Possible submission results (fixed enum):**

| Verdict | Meaning |
|---|---|
| `Accepted` | Solution accepted by the judge. |
| `Wrong Answer` | Output did not match expected. |
| `Time Limit Exceeded` | Exceeded time limit. |
| `Memory Limit Exceeded` | Exceeded memory limit. |
| `Runtime Error` | Crashed during execution. |
| `Compilation Error` | Did not compile. |
| `Submission Failed` | Submission could not be completed (judge/network issue reported by UI). |
| `Authentication Required` | Session expired or user logged out mid-run → run pauses. |
| `Problem Not Found` | Slug did not resolve to a problem page (404/redirect to list). |
| `Unknown Error` | Anything else; raw UI text is preserved in the journal record. |

## 8. Markdown input format

This section is the **normative specification** of the input format. Parsers, validators, tests,
and user documentation must follow it. File encoding is **UTF-8** (a UTF-8 BOM is tolerated).

### 8.1 Document structure

- A document consists of zero or more **problem sections**.
- Each problem section starts at a **level-1 ATX heading** (`# Title`) that appears **outside any
  code fence**. All content until the next level-1 heading belongs to that section.
- Content before the first level-1 heading is a **preamble**. A non-empty preamble (ignoring
  whitespace and HTML comments) produces warning `W-PREAMBLE-IGNORED`.
- Level-2+ headings inside a section (e.g. `## Approach`) are ordinary section content and do
  **not** start new problems.
- Because splitting must respect code fences (e.g. a shell snippet containing `# comment`), the
  implementation must split sections using a real CommonMark AST, never naive line matching
  (see CLAUDE.md §Architecture rules).

### 8.2 Problem section layout

```markdown
# <Problem title>

Problem URL: https://leetcode.com/problems/<slug>/
Language: <Language name>
Difficulty: <Easy | Medium | Hard>          <!-- optional -->
Tags: <tag, tag, ...>                       <!-- optional -->
Notes: <free text>                          <!-- optional -->

```<fence-language>
<solution code>
```
```

Rules:

1. **Title** — required (it is the H1 itself). Display-only; not used for routing when a URL is
   present.
2. **Metadata lines** — zero or more `Key: value` lines appearing after the heading and before
   the first code fence. A metadata line matches:
   `^[A-Za-z][A-Za-z0-9_-]*(\s+[A-Za-z][A-Za-z0-9_-]*)*:\s*.+$`
   (first colon separates key from value; value may contain colons).
3. **Recognized metadata keys** (case-insensitive; spaces/`-` equivalent):

   | Canonical key | Aliases | Required | Notes |
   |---|---|---|---|
   | `Problem URL` | `URL`, `Link` | No | Must match `https://leetcode.com/problems/<slug>/` (query strings and fragments allowed; `leetcode.com` only in MVP). |
   | `Language` | `Lang` | Conditional | Required if the code fence has no info string; forbidden to *conflict* with it. |
   | `Difficulty` | — | No | Free text; validated against Easy/Medium/Hard with warning only. |
   | `Tags` | — | No | Free text, preserved in the manifest. |
   | `Notes` | — | No | Free text, preserved in the manifest. |

   Unknown keys are preserved as extra metadata (forward-compatible) and logged at DEBUG level —
   never an error. Duplicate recognized keys in one section → error `E-DUP-METADATA`.
4. **Solution code block** — exactly one **fenced code block** (``` or `~~~`, ≥3 chars) is the
   solution: the **first** fence in the section. Additional fences → warning `W-EXTRA-CODE-IGNORED`
   (first fence wins). The fence's info string, when present, must map to the same language as
   `Language:` metadata → otherwise error `E-LANGUAGE-CONFLICT`. Missing fence → error
   `E-MISSING-CODE`. Empty/whitespace-only code → error `E-EMPTY-CODE`.
5. **Code is opaque text.** It is never executed, interpreted, or evaluated locally — only
   inserted into LeetCode's editor.

### 8.3 Language detection and mapping

Resolution order: `Language:` metadata, else fence info string, else error `E-MISSING-LANGUAGE`.
Alias mapping (case-insensitive; fence info may carry a longer CommonMark info string — only its
first word is used):

| Canonical | Aliases | LeetCode UI label (tentative — verify in Phase 0, TASKS P0-2) |
|---|---|---|
| `java` | `java` | Java |
| `cpp` | `cpp`, `c++`, `cc`, `cxx` | C++ |
| `c` | `c` | C |
| `csharp` | `csharp`, `c#`, `cs` | C# |
| `python3` | `python3`, `python`, `py` | Python3 |
| `javascript` | `javascript`, `js`, `node`, `nodejs` | JavaScript |
| `typescript` | `typescript`, `ts` | TypeScript |
| `go` | `go`, `golang` | Go |
| `rust` | `rust` | Rust |
| `kotlin` | `kotlin`, `kt` | Kotlin |
| `swift` | `swift` | Swift |
| `php` | `php` | PHP |
| `ruby` | `ruby`, `rb` | Ruby |
| `scala` | `scala` | Scala |
| `dart` | `dart` | Dart |

Anything else → error `E-UNSUPPORTED-LANGUAGE` listing the supported set. The canonical→label
mapping lives in one configuration table (single source of truth) used by both the parser and the
browser layer.

### 8.4 Problem slug resolution

- If `Problem URL` is present: extract `<slug>` from `/problems/<slug>/`; normalize (strip query/
  fragment, lowercase for comparison). Invalid URL shape → error `E-BAD-URL`.
- If absent: derive the slug from the title — lowercase; strip punctuation/symbols (keep
  letters, digits, whitespace); replace each run of whitespace with a single `-`; trim
  leading/trailing `-` (e.g. `Pow(x, n)` → `powx-n`, `Two Sum II - Input Array Is Sorted` →
  `two-sum-ii-input-array-is-sorted`). Derived slugs are flagged `slugSource=DERIVED` and
  **shown in the preview** so the user can catch mis-derivations before anything runs.
- If URL present and both a slug and title are available, no cross-check is performed in the MVP
  (LeetCode titles are not reliably slugifiable); the URL always wins.

### 8.5 Duplicate handling

If the same resolved slug appears more than once in a file: the **first** occurrence is kept;
later occurrences are marked `SKIPPED_DUPLICATE` with warning `W-DUPLICATE-PROBLEM`. The preview
shows them; they are never submitted.

### 8.6 File-level limits

| Limit | Default | Error code |
|---|---|---|
| Maximum file size | 5 MB | `E-TOO-LARGE` |
| Non-UTF-8 bytes | not allowed | `E-BAD-ENCODING` |
| Zero problem sections | not allowed | `E-NO-PROBLEMS` |
| Maximum problems per file | 500 | `E-TOO-MANY-PROBLEMS` |

These caps bound resource use and limit the blast radius of malformed or hostile input.

### 8.7 Error and warning codes

Errors (block the run for the affected problem; file-level errors block the whole run):

`E-BAD-ENCODING`, `E-TOO-LARGE`, `E-TOO-MANY-PROBLEMS`, `E-NO-PROBLEMS`, `E-MISSING-CODE`,
`E-EMPTY-CODE`, `E-MISSING-LANGUAGE`, `E-UNSUPPORTED-LANGUAGE`, `E-LANGUAGE-CONFLICT`,
`E-BAD-URL`, `E-DUP-METADATA`, `E-SECTION-EMPTY` (H1 with no content).

Warnings (run continues; surfaced in preview and report):

`W-PREAMBLE-IGNORED`, `W-EXTRA-CODE-IGNORED`, `W-DUPLICATE-PROBLEM`, `W-SLUG-DERIVED`,
`W-DIFFICULTY-UNRECOGNIZED`, `W-UNKNOWN-METADATA-KEY`.

Every diagnostic carries: code, problem index/title (when applicable), line number (when
applicable), and a human-readable message.

### 8.8 Valid example

````markdown
# Two Sum

Problem URL: https://leetcode.com/problems/two-sum/
Language: Java
Difficulty: Easy
Tags: Array, Hash Table

```java
class Solution {
    public int[] twoSum(int[] nums, int target) {
        // Solution implementation
        return new int[]{0, 1};
    }
}
```

# Valid Parentheses

Problem URL: https://leetcode.com/problems/valid-parentheses/
Language: Python

```python
class Solution:
    def isValid(self, s: str) -> bool:
        return True
```
````

### 8.9 Malformed examples (normative behavior)

````markdown
# No Code Problem
Language: Java
```
→ `E-MISSING-CODE` for this section; other sections still run.

# Bad Language
Language: Brainfuck
```brainfuck
+-[.-]
```
→ `E-UNSUPPORTED-LANGUAGE`.

# Conflict
Language: Java
```python
print("hi")
```
→ `E-LANGUAGE-CONFLICT`.

# No Language Anywhere
```someRandomLang
x = 1
```
→ `E-UNSUPPORTED-LANGUAGE` (fence info maps to nothing; no metadata).
````

### 8.10 Notes-collection format (alternative sectioning)

Study-notes exports (e.g. generated per-topic solution collections) may not use one H1 per
problem. Such a document instead has a collection header/intro, then one block per problem: a
numbered heading, a `LeetCode:` line, prose, a solution sub-heading, and one fenced code block:

````markdown
# LeetCode --- Linked List Problems

Solutions are written in Java. ...

1. Add Two Numbers

LeetCode: 2. Add Two Numbers

Approach
...

Java Solution

```java
class Solution { ... }
```

Complexity - Time: ...
````

Recognition rules (all boundaries anchored on AST fence spans per §8.1 — markers inside a fence
never split):

1. A **candidate start** is a numbered heading line (`1. Title`, `## 1. Title`,
   `Problem 1: Title`) outside any fence that is followed within the next few non-blank lines by
   a `LeetCode:` line, or a bare `LeetCode:` line outside any fence. A `LeetCode --- ...`
   collection header (dash separator, no problem number) is not a candidate.
2. A candidate counts only when a fenced code block follows it before the next candidate —
   recap tables and numbered approach step-lists therefore never create problems.
3. Notes sectioning replaces H1 sectioning when candidates exist and no H1 section fence
   precedes the first candidate (mixed documents keep §8.1 sectioning so no standard problem is
   dropped). Content before the first candidate is the preamble (§8.1 warning applies).
4. **Title** — the title from the `LeetCode:` line when present (problem number stripped),
   otherwise the numbered heading text.
5. **Slug** — a URL on the `LeetCode:` line
   (`LeetCode: https://leetcode.com/problems/<slug>/`) is used as the Problem URL (§8.4 URL
   source); otherwise the slug is derived from the title (§8.4 derivation, `W-SLUG-DERIVED`).
   The `LeetCode:` reference may also be a markdown link
   (`LeetCode: [2. Add Two Numbers](https://leetcode.com/problems/add-two-numbers/)`), possibly
   wrapped across physical lines by the export: the link target is the Problem URL and the link
   text (problem number stripped) is the title. Slug derivation (§8.4) likewise ignores markdown
   link targets in titles.
6. **Language** — the fence info string (§8.3) when present; otherwise a `<Language> Solution`
   (or `Solution in <Language>`) sub-heading before the fence; otherwise a collection-intro
   statement such as "Solutions are written in Java." before the first problem. The
   `LeetCode:` line itself is recognized metadata (canonical key `leetcode`) and never raises
   an unknown-key warning.
7. Each notes section then follows §8.2 rules 4–5 unchanged: its first fence is the solution
   (extra fences warn `W-EXTRA-CODE-IGNORED`), and all other validation is identical.

## 9. Functional requirements

| ID | Requirement |
|---|---|
| FR-01 | The application shall accept a UTF-8 `.md` file selected by the user (file dialog or path argument). |
| FR-02 | The application shall parse the file per §8 into a problem manifest without side effects. |
| FR-03 | The application shall validate every problem and report all diagnostics with codes and line numbers. |
| FR-04 | The application shall display a preview manifest (title, slug, slug source, language, code length/hash, diagnostics) before any browser action. |
| FR-05 | The application shall launch/reuse a dedicated-profile Chrome or Edge browser session via Playwright. |
| FR-06 | The application shall detect LeetCode login state and, if logged out, prompt the user to log in interactively and wait (with timeout). |
| FR-07 | The application shall never request, read into application state, log, persist, or transmit password or cookie values. |
| FR-08 | The application shall navigate to `https://leetcode.com/problems/<slug>/` for each problem and detect `Problem Not Found`. |
| FR-09 | The application shall select the language matching the manifest entry in the problem's language selector. |
| FR-10 | The application shall insert the solution code into the problem editor. |
| FR-11 | The application shall optionally run the code before submission when enabled in settings. |
| FR-12 | The application shall submit only after the configured confirmation gate (batch confirm in preview, or per-problem confirm). |
| FR-13 | The application shall wait for the verdict with a configurable timeout and map it to the enum in §7. |
| FR-14 | The application shall record every attempt in a local write-ahead journal before and after the submit action. |
| FR-15 | The application shall never re-submit automatically after an uncertain outcome (crash between submit click and result). |
| FR-16 | The application shall support pause, resume, cancel, and retry as described in §6–§7 of this brief and ARCHITECTURE.md §8–§9. |
| FR-17 | The application shall enforce a minimum delay between submissions, a per-run submission cap, and a consecutive-failure stop limit (configurable, cautious defaults). |
| FR-18 | The application shall generate a final Markdown report listing every problem, verdict, timing, and diagnostic. |
| FR-19 | The application shall persist settings and journal under the platform application-data directory. |
| FR-20 | The application shall log operational events to a local rolling log file with credential redaction. |
| FR-21 | The application shall skip in-run duplicate slugs and previously submitted identical (slug + content hash) solutions. |
| FR-22 | The application shall surface session expiry mid-run as `Authentication Required`, pause, and wait for re-login. |
| FR-23 | If LeetCode presents a CAPTCHA or bot-check challenge, the application shall stop automation, notify the user, and never attempt to bypass it. |

## 10. Non-functional requirements

| ID | Requirement |
|---|---|
| NFR-01 | **Privacy:** no password collection; no credential/cookie transmission outside the local browser; zero credential bytes in logs, reports, or settings (test-enforced). |
| NFR-02 | **Local-only:** no network calls from the application process other than those made by the controlled browser to LeetCode and its own static assets. |
| NFR-03 | **Performance:** app startup < 3 s on a mid-range machine; parsing a 500-problem file < 1 s; idle memory < 300 MB excluding the browser. |
| NFR-04 | **Reliability:** journal is crash-safe (append + fsync before submit); interrupted runs recover without silent duplicate submissions. |
| NFR-05 | **Usability:** a first-time user completes install → first successful submission in ≤ 15 minutes using only in-app guidance. |
| NFR-06 | **Compatibility:** Windows 10/11, macOS 12+, mainstream Linux (x64), with Chrome or Edge installed. |
| NFR-07 | **Observability:** every state transition of a run is visible in the UI and recorded in logs with timestamps. |
| NFR-08 | **Compliance posture:** human-like pacing, no CAPTCHA bypass, no scraping, user-initiated runs only; tool documented as unofficial (see §13). |
| NFR-09 | **Maintainability:** single language codebase; layering per ARCHITECTURE.md; test coverage of parser/validator at ≥ 90% line coverage. |
| NFR-10 | **Distribution:** installers require no Docker, no JVM install, no API keys, no subscription. |

## 11. MVP scope

**In scope for MVP (v1.0):**

- Markdown parsing + validation + preview per §8.
- Dedicated-profile browser session with interactive login and login-state detection.
- Navigation, language selection, code insertion, optional run, submit, verdict polling.
- Confirmation gates, rate limits, dedupe, write-ahead journal, interrupted-run handling.
- Pause / resume / cancel / retry.
- Settings (JSON) and final Markdown report.
- Swing + FlatLaf desktop UI (file picker, preview table, progress, controls, report view).
- Installers for Windows, macOS, Linux via jpackage (built per-platform; see DEPLOYMENT.md).
- Automated tests against local HTML fixtures — never against real LeetCode (see TESTING.md).

**Explicitly out of scope for MVP:** CLI mode, auto-update, SQLite, macOS notarization (documented
workaround instead), multiple solutions per problem, "already accepted on LeetCode" pre-check,
multi-account support, i18n, scheduling.

## 12. Future enhancements

- Optional CLI mode sharing the same core (ADR-017).
- In-app update checker against GitHub Releases (ADR-016).
- SQLite-backed history with search (ADR-007 revision point).
- Skip-if-already-accepted pre-check by reading the problem's submission list.
- HTML report export; multiple candidate solutions per problem; per-language default snippets.
- Signed/notarized macOS builds (ADR-015) and signed Windows builds (EV/OV code signing).
- Optional local HTTP-free "dry-run only" CI mode for parser reuse as a library.

## 13. Known limitations

1. **Unofficial tool.** LeetMd interacts with LeetCode only through its public web UI in a real
   browser, but it is still unofficial. LeetCode's Terms of Service prohibit crawling/scraping
   and interference with the service (source: leetcode.com/terms). Users are responsible for
   reviewing the Terms and deciding whether their use is acceptable. We make no representation
   that LeetCode permits or supports automation.
2. **Fragile UI selectors.** Automation depends on LeetCode's DOM. Redesigns will break
   selectors; mitigations (page objects, resilient selectors, fixture tests, manual regression
   checklist) reduce but do not eliminate this risk.
3. **No official LeetCode submission API is known to be publicly documented.** Unofficial
   endpoints exist but are out of scope by policy (ADR-006). Their availability is not assumed
   anywhere in this design.
4. **Bot-check / CAPTCHA exposure.** Even legitimate browser automation may trigger LeetCode's
   anti-bot measures. The tool stops and hands control to the user; it never bypasses them
   (FR-23). Frequency is unknown — an open question (DECISIONS.md OQ-3).
5. **Rate limits unknown.** Conservative defaults are proposed (ADR-012) and must be calibrated
   manually; LeetCode publishes no official limits.
6. **Chrome/Edge required.** The MVP does not bundle a browser (ADR-005); systems with only
   Firefox are unsupported initially.
7. **Platform packaging caveats.** Unsigned macOS builds trigger Gatekeeper prompts; unsigned
   Windows builds trigger SmartScreen warnings (DEPLOYMENT.md §7). Signing requires paid
   certificates (ADR-015).
8. **Editor interaction risk.** Entering code into LeetCode's editor (CodeMirror-based as of
   research date) is the most fragile step; fallback strategies are specified in
   ARCHITECTURE.md §6.2 but require Phase 0 verification (OQ-1).

## 14. Success criteria

| # | Criterion | Measure |
|---|---|---|
| SC-1 | End-to-end batch submission works on the developer's primary OS for a 10-problem file across ≥ 3 languages. | Manual run logged in TESTING.md §12. |
| SC-2 | Parser/validator suite covers all §8 rules including every error code. | Tests green; coverage ≥ 90% on parser packages. |
| SC-3 | Zero credential material in logs, settings, journal, or reports under any tested flow. | Automated redaction tests + manual log audit (TESTING.md §9, §12). |
| SC-4 | A crash during submission never yields an automatic duplicate submission on restart. | Interrupted-submission tests + manual kill -9 drill. |
| SC-5 | Install → first submission ≤ 15 minutes for a new user following only in-app/README guidance. | Timed usability pass. |
| SC-6 | Installers for all three OSes build from documented commands on a clean machine. | DEPLOYMENT.md release checklist executed. |
| SC-7 | Every run produces a complete, accurate final report matching the journal. | Report-vs-journal consistency test. |
