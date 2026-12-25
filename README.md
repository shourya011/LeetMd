# LeetMd

**Local-first, Markdown-driven helper for submitting LeetCode solutions through a real browser.**

LeetMd reads a Markdown file of problems + solutions, opens your **real** Chrome/Edge
browser, drives the LeetCode UI to run/submit them with honest pacing, journals every attempt
in an append-only JSONL file, and writes a Markdown report. It never calls LeetCode's API,
never asks for your password, and never stores your credentials.

> ### ⚠️ Unofficial tool — read this
> LeetMd is an independent, **unofficial** project. It is **not** endorsed, supported, or
> affiliated with LeetCode. It interacts with LeetCode only through its public web UI in a
> browser you control, but it is still unofficial.
>
> - LeetCode's Terms of Service prohibit scraping, crawling, and interfering with the service.
>   LeetMd is a manual-assist tool: **you** log in, **you** review each submission at a
>   confirmation gate, and runs respect human-like pacing. Review LeetCode's Terms yourself
>   before using it.
> - Use it only on **your own account**, for problems you authored or have the right to submit.
> - Report a security concern: open an issue on the project repository or email the maintainer
>   listed in `DEPLOYMENT.md §12`.

---

## Table of contents

1. [What it does](#what-it-does)
2. [Install](#install)
   - [Windows](#windows)
   - [macOS](#macos)
   - [Linux](#linux)
   - [Any OS with a JRE 17+ (no installer)](#any-os-with-a-jre-17-no-installer)
3. [First run](#first-run)
4. [The Markdown format (quickstart)](#the-markdown-format-quickstart)
5. [Reporting & journaling](#reporting--journaling)
6. [Troubleshooting](#troubleshooting)
7. [Security & integrity](#security--integrity)
8. [Documentation index](#documentation-index)
9. [License](#license)

---

## What it does

- **Parses** a Markdown problem list (titles, LeetCode URLs, language, solution code).
- **Validates** it and previews what will run before anything is submitted.
- **Drives a real browser** (Playwright persistent context = your normal Chrome/Edge profile)
  to navigate each problem, insert the code, and click **Run** / **Submit** — exactly as you
  would, with no API and no credential handling.
- **Confirms** each batch with a gate you must approve; nothing is sent without your click.
- **Journals** every attempt honestly (INTENT → RESULT) in an append-only file; if the app is
  killed mid-submit, it never auto-resubmits — it asks you how to resolve the dangling intent.
- **Reports** a Markdown summary after each run.

See `PROJECT_BRIEF.md` for the full product spec and `ARCHITECTURE.md` for how the layers fit
together.

---

## Install

Requirements: **Java 17+** is bundled into the installers; for the JRE-only path you need your
own **JRE 17+**. A **Chrome or Edge** browser installed on the machine is required (LeetMd
drives the UI in your existing browser profile).

All MVP builds are **unsigned** (signing is a planned post-MVP step — see `DECISIONS.md` ADR-015).
The platform "unknown publisher" warnings below are expected, not a defect. **Checksums are the
trust anchor** until signing exists — always verify (see [Security & integrity](#security--integrity)).

### Windows

1. Download `LeetMd-<version>-windows-x64.exe` from the release page and verify its SHA-256.
2. Double-click. **SmartScreen** may say *"Windows protected your PC"* →
   **More info → Run anyway** (expected for unsigned MVP builds).
3. Choose the per-user install (no admin needed). Launch from the Start Menu.
4. Chrome/Edge must be installed.

### macOS

1. Download `LeetMd-<version>-macos-<arch>.dmg`, verify SHA-256, open it, drag **LeetMd** to
   Applications.
2. On first launch macOS Gatekeeper may block it (*"app is damaged"* / can't be opened).
   Right-click **LeetMd → Open**, or run `xattr -cr /Applications/LeetMd.app` from Terminal,
   then open again. This is expected for unsigned builds (see `DEPLOYMENT.md §7.2`).
3. Chrome/Edge must be installed.

### Linux

Two options (pick one):

- **Portable tarball** — download `LeetMd-<version>-linux-x64.tar.gz`, verify SHA-256, then:
  ```bash
  tar -xzf LeetMd-<version>-linux-x64.tar.gz
  ./LeetMd/bin/LeetMd
  ```
  No root required.
- **Debian/Ubuntu `.deb`** — download `leetmd_<version>_amd64.deb`, verify SHA-256, then
  install as root:
  ```bash
  sudo dpkg -i leetmd_<version>_amd64.deb
  leetmd            # launches /usr/bin/leetmd
  ```
  The `.deb` installs to `/opt/leetmd`, adds a `/usr/bin/leetmd` launcher, a desktop menu
  entry, and a hicolor icon. (`dpkg -i` needs `sudo` on any distro.)

> Packages are built by the scripts in `packaging/` (`linux.sh`, `windows.ps1`, `macos.sh`).
> The Linux `.deb` is produced by `packaging/build-deb.sh` via `dpkg-deb
> --root-owner-group` (no `fakeroot` required). See `DEPLOYMENT.md §5`.

### Any OS with a JRE 17+ (no installer)

Download `leetmd-<version>-all.jar` and run it directly:

```bash
java -jar leetmd-<version>-all.jar
```

This is the same self-contained artifact the installers bundle; it just skips the native
launcher/shortcut.

---

## First run

1. **Launch** LeetMd from your Start Menu / Applications / the launcher script.
2. **Open your Markdown file** (menu *File → Open*, or the Open button). A preview appears with
   each problem's title, slug, language, and any diagnostics.
3. **Review** the preview. Fix anything flagged (bad slug, missing code, unsupported language).
4. **Start the run**. LeetMd opens your browser on LeetCode.
   - If you're **logged out**, it shows a login-wait banner and pauses — **you** log in manually
     in that browser window. LeetMd never shows a password field.
   - If a **challenge / CAPTCHA** appears, the run pauses; you solve it, then resume.
5. **Approve the batch confirmation gate** when prompted. Nothing is submitted until you confirm.
6. When the run finishes, the **report** opens (also saved under your app-data `reports/`
   folder). Each submitted problem has a verdict; anything interrupted is listed under
   *Interrupted / needs attention*.

Settings (browser channel, delay between submissions, run-before-submit, confirmation mode) live
in the Settings panel and persist in your app-data directory.

---

## The Markdown format (quickstart)

A problem file is a Markdown document where each `# Level-1 heading` starts a new problem. The
first fenced code block in the section is the solution. Example:

````markdown
# Two Sum

Problem URL: https://leetcode.com/problems/two-sum/
Language: Java
Difficulty: Easy

```java
class Solution {
    public int[] twoSum(int[] nums, int target) {
        // ...your solution...
    }
}
```

# Valid Parentheses

Problem URL: https://leetcode.com/problems/valid-parentheses/
Language: Python3

```python3
class Solution:
    def isValid(self, s: str) -> bool:
        # ...your solution...
```

# Fizz Buzz

# (no URL → slug is derived from the title "fizz-buzz")
Language: C++

```cpp
class Solution { /* ... */ };
```
````

Key rules (full normative spec in **`PROJECT_BRIEF.md §8`**):

- One problem per `# H1` heading. Content before the first heading is a preamble and ignored
  (with a warning).
- `Problem URL:` must be `https://leetcode.com/problems/<slug>/`. If omitted, the slug is
  derived from the title (lower-cased, punctuation stripped).
- `Language:` (or the code fence's info string) selects the LeetCode language. Supported
  languages and aliases are listed in `PROJECT_BRIEF.md §8.3`.
- Exactly one fenced code block per problem — that's the solution. Code is never executed
  locally; it is only inserted into the editor.
- Optional `Difficulty:`, `Tags:`, `Notes:` lines are preserved.
- **Study-notes collections also work** (spec `PROJECT_BRIEF §8.10`): a file with one
  collection title/intro and numbered problems — `1. Add Two Numbers`, a `LeetCode: 2. Add Two
  Numbers` line (or a full problem URL), then its fenced solution under a `Java Solution`
  heading — is split into one problem per numbered heading. See `examples/linked-list-notes.md`.
  Slugs are derived from each problem title (watch for the derived-slug warning in the preview);
  when a fence has no language tag, the language is taken from the `... Solution` heading or the
  collection intro ("Solutions are written in Java.").

---

## Reporting & journaling

- **Journal** (`submissions.jsonl` in your app-data directory) is append-only: every attempt
  records an `INTENT` then a `RESULT`. Records are never edited in place. If the app is killed
  mid-submit, the next start offers a recovery prompt listing each dangling intent with three
  explicit, confirmed choices — **never** an automatic re-submit (design rule FR-15).
- **Report** (`leetmd-report-<runId>.md`) summarizes the run: settings used, a per-problem
  results table, skipped items, and an *Interrupted / needs attention* section. It also records
  the LeetMd version for traceability.

---

## Troubleshooting

| Symptom | Fix |
|---|---|
| "browser not found" on start | Install Chrome/Edge, or set the browser channel to `chrome`/`msedge` in Settings |
| App opens but page never loads | Check connectivity to leetcode.com in that same browser window |
| "Profile in use" / browser won't start | Close other LeetMd/Chrome instances; the profile recovers like a normal crash |
| Killed mid-run | Restart; use the recovery prompt — verify on site, then mark resolved or re-submit |
| SmartScreen / Gatekeeper block | Expected for unsigned MVP — see [Install](#install) |
| App won't start on Linux | Run on a desktop session, not a headless/SSH-only server |

Full table and the interrupted-run recovery flow: **`DEPLOYMENT.md §11`**. Build/packaging and
first-run expectations: **`DEPLOYMENT.md §3, §7.4`**.

---

## Security & integrity

- **Verify checksums.** Every release ships a `SHA256SUMS.txt`. Before installing:
  ```bash
  sha256sum -c SHA256SUMS.txt          # Linux/macOS
  Get-FileHash leetmd-*.exe | ...      # Windows (compare to the published hash)
  shasum -a 256 -c SHA256SUMS.txt      # macOS alternative
  ```
- **HTTPS only.** Download installers from the official release page over HTTPS; never from
  ad-hoc chat links without a checksum.
- **No credentials.** LeetMd uses your browser profile only; it never stores LeetCode secrets
  and never sends them anywhere.
- **Honest logging.** Application logs avoid cookie values (see `TESTING.md` SEC-11).
- **Report a vulnerability** to the maintainer email / repo issue in `DEPLOYMENT.md §12`.

---

## Documentation index

| Document | What's inside |
|---|---|
| `PROJECT_BRIEF.md` | Product spec, requirements, the Markdown format (§8), compliance stance (§13) |
| `TECH_STACK.md` | Languages, libraries, and why each was chosen (§12) |
| `ARCHITECTURE.md` | Layered design, diagrams, journal invariant, recovery model |
| `DECISIONS.md` | Architecture Decision Records (ADR-001..) and open questions |
| `CLAUDE.md` | Engineering rules, phase discipline, evidence expectations |
| `TASKS.md` | Phase roadmap and task statuses |
| `TESTING.md` | Test strategy, error/security matrices, release checklist (§13) |
| `DEPLOYMENT.md` | Build, packaging, install, release, troubleshooting |
| `CHANGELOG.md` | Version history (Keep-a-Changelog style) |

---

## License

See `LICENSE` in the repository. LeetMd is provided as-is, without warranty, as an unofficial
tool. Your use of LeetCode remains governed by LeetCode's own Terms of Service.
