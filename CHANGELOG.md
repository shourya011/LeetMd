# Changelog

All notable changes to LeetMd are documented here. The format is based on
[Keep a Changelog](https://keepachangelog.com/), and this project adheres to
[Semantic Versioning](https://semver.org/) (`MAJOR.MINOR.PATCH`).

> **Unofficial tool.** LeetMd is not affiliated with LeetCode. See `README.md` and
> `PROJECT_BRIEF.md §13` for the compliance posture.

## [1.0.0] — 2026-12-24

First release candidate.

### Added
- Markdown-driven problem list parsing and validation (`PROJECT_BRIEF.md §8`), with a live
  preview of every problem's title, slug, language, and diagnostics before any run.
- Real-browser automation via Playwright persistent context: navigate problems, insert code
  into the LeetCode editor, and click **Run** / **Submit** — no API, no credential handling.
- Authentication via your own logged-in browser profile; logged-out runs pause with a
  login-wait banner (the app never shows a password field). Challenge/CAPTCHA pauses automation
  for you to solve manually.
- Batch submission with a mandatory **confirmation gate** — nothing is submitted without your
  click — and human-like pacing (configurable delay between submissions).
- Append-only JSONL journal (`submissions.jsonl`) with an INTENT→RESULT invariant and a
  single-writer append model. Interrupted runs are never auto-resubmitted; a startup recovery
  prompt offers Verify-on-site / Mark-resolved / Re-submit (FR-15).
- Markdown run report (`leetmd-report-<runId>.md`) with settings, per-problem results, skipped
  items, and an *Interrupted / needs attention* section. The report now records the LeetMd
  version for traceability.
- Full Swing UI (FlatLaf): file open, run panel, settings, report view, About/Errors/Shortcuts,
  and first-run guidance.
- Cross-platform packaging scripts: `packaging/linux.sh` (app-image tar.gz + `.deb`),
  `packaging/windows.ps1` (WiX `.exe`), `packaging/macos.sh` (`.dmg`), plus a
  `.github/workflows/build.yml` 3-OS verify+package matrix (no secrets).
- Linux `.deb` built without `fakeroot` via `packaging/build-deb.sh`
  (`dpkg-deb --root-owner-group`): installs to `/opt/leetmd`, adds `/usr/bin/leetmd`, a desktop
  menu entry, and a hicolor icon.
- JRE-only fallback artifact `leetmd-<version>-all.jar` (`java -jar …`).
- Hardening: JaCoCo coverage gates (parser ≥ 90%, run/persist ≥ 80%), integration + security
  test packs, dependency audit, and a `kill -9` recovery drill.

### Changed
- Version embedded in the **About box** (reads the JAR manifest `Implementation-Version`) and now
  also in the **report header**.
- `DEPLOYMENT.md` corrected: the shaded `-all.jar` (not the thin jar) is the jpackage input; the
  thin jar is retained only as a non-packaged artifact.

### Fixed
- Logback ≥ 1.5.13 compatibility: `conversionRule` uses `class=` and a `Supplier`-based converter
  (no `converterClass` deprecation); `LogPatternIntegrationTest` reads the updated attribute.
- Dependency pins bumped per the audit (ADR-023): Jackson 2.17.2 → 2.22.2, Logback 1.5.6 →
  1.5.13, maven-shade 3.5.3 → 3.6.1.

### Known limitations
- **Manual site-validation gates are not yet executed** (`TESTING.md §12`, M-01..M-22): the live
  LeetCode end-to-end path (real login, submission landing, verdict matching, kill-mid-submit
  duplicate check) is pending runs on the maintainer's own account and machine. Offline/scripted
  equivalents (fixture E2E, integration, security, the `kill -9` drill) all pass.
- **Unsigned builds.** Windows SmartScreen and macOS Gatekeeper warnings are expected; checksum
  verification (`SHA256SUMS.txt`) is the trust anchor until code signing lands (ADR-015).
- **Windows/macOS installers are authored but not built in the Linux dev sandbox** (P11-1/P11-2):
  run `packaging/windows.ps1` / `packaging/macos.sh` on the respective OS to produce them.
- Convered selectors target LeetCode's current UI; breakage there is a PATCH release
  ("LeetCode UI compatibility fix").
