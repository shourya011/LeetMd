# DEPLOYMENT.md — LeetMd

**Document version:** 1.0 (2026-12-24)
**Scope:** From a clean checkout to a friend double-clicking an installer. Covers development
setup, builds, per-OS packaging, installation, distribution, updates, troubleshooting, and
distribution security. No Docker, no cloud, no database — ever (see [DECISIONS.md](DECISIONS.md)
ADR-010).

**Section map:** §1 scope · §2 prerequisites · §3 dev setup & local execution · §4 build ·
§5 platform packaging · §6 updates · §7 installation & platform warnings · §8 release
checklist · §9 distribution strategy · §10 versioning · §11 troubleshooting · §12 distribution
security.

---

## 1. Scope: development vs. build vs. distribution

| Plane | Who | What | Where documented |
|---|---|---|---|
| **Development** | Maintainer | JDK + Maven + IDE; run from source; run offline test suites | §3 |
| **Build** | Maintainer | `mvn verify` → jars (thin + shaded fat-jar fallback) | §4 |
| **Packaging** | Maintainer (per OS) | jpackage → native installer (exe/msi, dmg, deb/tar) | §5 |
| **Distribution** | Maintainer → users | Publish installers + checksums; users install per §7 | §9, §7 |
| **Updates** | Users | Manual re-download for MVP (auto-check deferred, ADR-016) | §6 |

**Hard constraints (from the product brief):** users never install Java, Docker, Node, or a
database; no API keys; no subscription; jpackage cannot cross-compile — each OS artifact is
built on that OS (CI matrix optional, ADR-022).

---

## 2. Prerequisites

### 2.1 End users

| Requirement | Details |
|---|---|
| Operating system | Windows 10/11 (x64) · macOS 12+ (x64 or arm64) · mainstream Linux desktop (x64) |
| Browser | **Google Chrome or Microsoft Edge** installed (required at first run; Firefox unsupported in MVP — ADR-005) |
| Disk | ~200 MB free (install + profile + logs) |
| Network | Internet access to `leetcode.com` when running submissions |
| **Not required** | Java/JRE, Docker, Node, Python, database, API keys, accounts with us |

### 2.2 Developers / release builders

| Tool | Version | Purpose |
|---|---|---|
| JDK | 17+ (same JDK provides `jpackage`; check `jpackage --version`) | compile, test, package |
| Maven | 3.8+ | build (`mvn -version` must show the intended JDK) |
| Git | any recent | version control |
| Chrome or Edge | current | browser automation + fixtures |
| **Windows packaging only** | WiX Toolset **3.x** on PATH | `jpackage --type exe/msi` requires it (JDK 17's jpackage does not accept WiX 4 — verify against your JDK's docs) |
| **macOS packaging only** | Xcode command-line tools (`xcode-select --install`) | icons, optional signing |
| **Linux `deb` only** | `fakeroot` + `dpkg-deb` | `jpackage --type deb` |
| **Linux `rpm` only** | `rpmbuild` | `jpackage --type rpm` (optional; tar.gz needs nothing extra) |

---

## 3. Development setup and local execution

```bash
git clone <repo-url> leetmd
cd leetmd
mvn -q verify            # compiles + runs ALL offline tests (must be green)
mvn spotless:apply       # format before committing
```

Run from source (dev machine with display):

```bash
mvn -q compile exec:java -Dexec.mainClass=com.leetmd.app.Main
# or run com.leetmd.app.Main from the IDE
```

Development behaviors:

- Logs: console (dev) + rolling file under the platform app-data dir (`logs/leetmd.log`).
- Settings/journal: created with safe defaults on first run (paths in §5.1 of ARCHITECTURE.md).
- Tests are **offline**: Playwright fixture tests launch a real Chrome against
  `localhost` only. Nothing in `mvn test` contacts leetcode.com (TESTING.md §1).
- Debug mode: `-Dleetmd.debug=true` (or settings) → DEBUG logging.

---

## 4. Build instructions (jars)

```bash
mvn -q clean verify                      # tests + Spotless check + thin jar
mvn -q package -DskipTests               # thin jar + shaded fat jar (after tests are green)
```

Artifacts (in `target/`):

| Artifact | Contents | Use |
|---|---|---|
| `leetmd-<version>.jar` | app only (no deps) | produced by the build but **not** used for packaging; kept for IDE/advanced use |
| `leetmd-<version>-all.jar` | app + runtime deps (Shade) | **the jpackage input (§5)** and the **JRE-17+ fallback**: `java -jar leetmd-<version>-all.jar` |

> **Drift note (P12-2):** an earlier draft listed the thin jar as the jpackage input. A thin jar
> has no runtime dependencies, so it cannot launch as the packaged app. `packaging/*` scripts
> therefore stage **`leetmd-<version>-all.jar`** as the `--main-jar`. The thin jar is retained
> only as a non-packaged artifact.

Sanity check both jars on the build machine before packaging: launch, open the fixture kata
file, confirm preview renders, quit.

---

## 5. Platform-specific packaging

**Common flow (all OSes):**

1. Build the shaded fat jar `leetmd-<version>-all.jar` (§4 — `mvn package` also produces the thin
   `leetmd-<version>.jar`, which is **not** used for packaging).
2. Stage input dir: `target/pkg-input/` containing the shaded `-all.jar` + `META-INF` resources
   only (no test fixtures — see §12).
3. Run `jpackage` **on the target OS** with the commands below (it runs `jlink` itself unless
   `--runtime-image` is given; the bundled runtime is trimmed automatically for classpath
   apps — **verify the packaged app launches**, smoke tests in §8).
4. Output lands in `target/dist/`.

Base invocation (illustrative — final flags recorded in `packaging/` scripts once Phase 11
lands; TASKS P11-*):

```bash
jpackage \
  --name LeetMd \
  --app-version 1.0.0 \                 # NUMERIC x.y.z only (§10)
  --input target/pkg-input \
  --main-jar leetmd-1.0.0-all.jar \
  --main-class com.leetmd.app.Main \
  --icon packaging/icons/<platform-icon> \
  --dest target/dist
```

### 5.1 Windows (build on Windows)

```bash
# WiX 3.x installed and on PATH (§2.2)
jpackage --type exe --win-menu --win-shortcut --win-per-user-install ... # + base args
# alternative: --type msi
```

- `--win-per-user-install` avoids requiring admin rights (recommended for students).
- Result: `target/dist/LeetMd-1.0.0.exe` (or `.msi`).
- Fallback artifact: the shaded jar (§4) for users who have a JRE.

### 5.2 macOS (build on macOS)

```bash
# Xcode CLT installed; icons: packaging/icons/app.icns
jpackage --type dmg ... # + base args
# optional later, needs Apple Developer ID (ADR-015):
#   jpackage --mac-sign --mac-package-identifier io.leetmd.app --type dmg ...
```

- Result: `target/dist/LeetMd-1.0.0.dmg`.
- Unsigned builds are acceptable for MVP **with** the documented Gatekeeper steps (§7.2).

### 5.3 Linux (build on Linux)

```bash
# portable (no extra tools):
jpackage --type app-image ... && tar -czf target/dist/LeetMd-1.0.0-linux-x64.tar.gz -C target/dist LeetMd
# distro package — jpackage --type deb hard-requires fakeroot (often absent, no root here);
# packaging/build-deb.sh stages the same app-image and builds with `dpkg-deb --root-owner-group`
# instead (equivalent .deb, no fakeroot):
./packaging/build-deb.sh
```

- Result: `LeetMd-<version>-linux-x64.tar.gz` (portable) and `leetmd_<version>_amd64.deb`.
- The `.deb` (via `build-deb.sh`) installs to `/opt/leetmd`, adds a `/usr/bin/leetmd` launcher,
  a `leetmd.desktop` menu entry, and a hicolor icon (`/usr/share/icons/hicolor/256x256/apps`).
  `dpkg -i` needs root/`sudo`, as on any distro.
- The app-image tarball needs no root and no extra tooling — unzip and run `LeetMd/bin/LeetMd`.

### 5.4 CI matrix (optional, ADR-022)

GitHub Actions jobs on `windows-latest`, `macos-latest`, `ubuntu-latest`: checkout → setup JDK
17+ (Temurin 21 in the shipped `build.yml`) → `mvn verify` → jpackage → upload artifacts. No
secrets required (a design virtue, ADR-022). If CI is not adopted, §5.1–5.3 run manually on each
maintainer machine/VM.

---

## 6. Updates

**MVP (current):** updates are manual.

1. Check the release channel (§9) for a newer version (About box shows the running version).
2. Download the new installer + verify its SHA-256 (§12).
3. Install over the previous version (same per-user location; jpackage upgrades in place).
4. **Data survives upgrades:** settings, journal, browser profile, logs, and reports live in
   the app-data directory (ARCHITECTURE §10.1) — installers never touch them. Uninstalling
   does **not** delete them by default; document "how to reset" = delete the app-data folder.
5. Read the CHANGELOG for migration notes (e.g., `settings.json` schema bumps — the app backs
   up incompatible settings and starts fresh with notice, ADR-007).

**Post-MVP:** read-only update check against a GitHub Releases manifest, opening the user's
browser — never silent self-download/exec (ADR-016, `Proposed`).

---

## 7. Installation and platform security warnings

> All MVP builds are **unsigned** (signing decision pending — ADR-015). The warnings below are
> expected, not a defect. Checksums (§12) are the trust anchor until signing exists.

### 7.1 Windows installation

1. Download `LeetMd-<version>.exe` (or `.msi`) from the official release page; verify SHA-256.
2. Double-click. **SmartScreen** may show *"Windows protected your PC"* for unsigned binaries:
   click **More info → Run anyway** (this is expected for MVP; ADR-015 explains when it stops).
3. Choose install scope (per-user default, no admin needed).
4. Launch from the Start Menu shortcut; Chrome/Edge must be installed (§2.1).
5. Uninstall: Settings → Apps → LeetMd. App data (§10.1 of ARCHITECTURE) is left behind
   intentionally — delete `%APPDATA%\LeetMd` + `%LOCALAPPDATA%\LeetMd` for a full reset.

### 7.2 macOS installation

1. Download `LeetMd-<version>.dmg`; verify SHA-256.
2. Open the dmg, drag **LeetMd** to Applications.
3. First launch — **Gatekeeper** (*"cannot be opened because it is from an unidentified
   developer"* / *"is damaged"* for quarantined unsigned apps) is expected. Choose **one**:
   - Right-click the app → **Open** → Open (once), or
   - Terminal: `xattr -cr /Applications/LeetMd.app` then launch normally.
4. Chrome/Edge must be installed. Data lives in `~/Library/Application Support/LeetMd/`.
5. When ADR-015 signing + notarization is funded, these steps disappear for future releases —
   note the change here at that time.

### 7.3 Linux installation

1. **Debian/Ubuntu:** verify SHA-256, then `sudo dpkg -i leetmd_<version>_amd64.deb`
   (or `sudo apt install ./leetmd_<version>_amd64.deb` to resolve deps).
2. **Portable:** extract the tar.gz anywhere, `chmod +x LeetMd/LeetMd`, run
   `./LeetMd/LeetMd`.
3. A graphical session (X11/Wayland) is required — headless servers are unsupported
   (ARCHITECTURE §14). Chrome/Edge required.
4. Data: `~/.local/share/leetmd/`.

### 7.4 First-run expectations (all platforms)

- A Chrome/Edge window opens under a dedicated profile → the app asks you to log in to
  LeetCode **in that window** (by design — the app never sees your password; ARCHITECTURE §7).
- If no supported browser is found, the app shows an actionable error instead of failing
  silently (TESTING ERR-10).

---

## 8. Release checklist

Run top-to-bottom for every release. Pairs with TESTING.md §13 (test evidence). Owner approval
is mandatory before publishing (CLAUDE.md §9).

- [ ] `mvn -q clean verify` green on each build OS (unit + fixture browser + E2E)
- [ ] `mvn spotless:check` green; dependency audit recorded (ADR-023, TESTING SEC-10)
- [ ] All §12 security items complete
- [ ] Version bumped everywhere: `pom.xml`, CHANGELOG, About box (§10)
- [ ] Packaged installers built from a **clean checkout** on each OS (§5)
- [ ] Smoke test per OS: install → launch → fixture preview → (live: one real submission,
      maintainer account, TESTING §12) → uninstall
- [ ] Fallback fat-jar smoke-tested once per release
- [ ] SHA-256 checksums generated for every artifact (§12)
- [ ] Release notes written: what changed, known limitations, platform caveats (Gatekeeper/
      SmartScreen reminders), link to docs
- [ ] Documentation consistency pass (TASKS P12-2): eight docs match the code; ADR statuses
      truthful; open questions updated
- [ ] Artifacts + checksums + notes staged on the distribution channel (§9)
- [ ] Owner approval recorded (date + name/decision) → publish

---

## 9. Distribution strategy

- **Primary channel:** GitHub Releases (public or friend-circle repo) — HTTPS, versioned,
  supports large binaries, hosts the CHANGELOG. Fallback: any trusted HTTPS file host the
  maintainer controls (college drive, personal site) with the same naming + checksum rules.
- **Artifact naming:** `LeetMd-<version>-<os>-<arch>.<ext>` — e.g.
  `LeetMd-1.0.0-windows-x64.exe`, `LeetMd-1.0.0-macos-arm64.dmg`,
  `LeetMd-1.0.0-linux-x64.deb`. Always ship `SHA256SUMS.txt` beside them.
- **Source of truth:** every published binary corresponds to a tagged commit (`v<version>`);
  the tag's source must reproduce the build via documented commands (§4–§5).
- **What we never do:** distribute through third-party "software mirrors", embed update
  callbacks, bundle browser profiles or any user data, or require accounts/payments.
- **Reach:** README + direct links; in-app About box points to the release page.

---

## 10. Versioning

- **Scheme:** semantic versioning `MAJOR.MINOR.PATCH` (e.g., `1.0.0`).
  - MAJOR: input-format breaks or data-layout migrations users must act on
  - MINOR: features, new languages, UI improvements
  - PATCH: fixes, selector updates for LeetCode UI changes
- **jpackage constraint:** `--app-version` must be **numeric dotted** — no `-SNAPSHOT`, no
  pre-release suffixes in packaged artifacts (SNAPSHOT allowed in `pom.xml` during dev only).
- **Tags:** `v1.0.0` in git; CHANGELOG.md entry per tag (Keep-a-Changelog style: Added /
  Changed / Fixed / Known limitations).
- **Selector-only emergency fixes** (LeetCode changed its DOM): bump PATCH, note
  "LeetCode UI compatibility fix" prominently — this will be the most common release type.

---

## 11. Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| `jpackage` fails: "WiX not found" | WiX 3.x missing/not on PATH (Windows) | Install WiX 3.x; restart shell; verify `candle -?` works (§2.2) |
| `jpackage` fails: wrong WiX major version | WiX 4+ with JDK 17's jpackage | Install WiX 3.x (or newer JDK whose docs confirm WiX 4 support) |
| `jpackage` fails: invalid `--app-version` | version like `1.0.0-SNAPSHOT` | Use numeric `x.y.z` for packaging (§10) |
| macOS: *"app is damaged"* / Gatekeeper block | unsigned + quarantine attribute | `xattr -cr /Applications/LeetMd.app` or right-click → Open (§7.2) |
| Windows SmartScreen warning | unsigned binary | More info → Run anyway (§7.1) |
| App opens, immediately: "browser not found" | Chrome/Edge not installed or odd install path | Install Chrome/Edge; or switch channel to `msedge`/`chrome` in settings |
| "Profile in use" / browser won't start | second app instance, or Chrome crashed holding the profile | Close other LeetMd/Chrome instances; profile recovers like a normal browser crash; delete only `browser-profile/` as last resort (**logs out**) |
| Browser opens but page never loads | network/proxy/VPN interfering | Check connectivity to leetcode.com manually in that same window |
| App won't start on Linux | no graphical session | Run on a desktop session, not SSH-only/headless |
| Log file missing | wrong data dir / first-run failure | About box shows data paths; check console output when launching from terminal |
| Test suite fails Playwright step | Chrome missing on build machine, or stale fixtures | Install Chrome; re-read TESTING §7; do **not** point tests at leetcode.com |
| Unexpected app behavior to report | — | Attach `logs/leetmd.log` **after** checking it contains no personal data (it shouldn't — §12); include OS/browser/app versions |

### 11.1 Interrupted-run recovery (manual flow)

If the app was killed, the network dropped, or a submit outcome was uncertain, the journal
(`submissions.jsonl`, schema `v1`) still holds an **INTENT with no RESULT** — a *dangling
intent*. On the next start the recovery prompt lists each one with its record details
(run id, slug, language, code-SHA prefix, timestamp) and offers exactly three explicit
choices (FR-15 — every resolution needs your confirmation; nothing is ever auto-resubmitted):

1. **Verify on site** — a *read-only* check of the problem's recent submissions list: the
   app reads the rows (no clicks, no typing) and suggests whether an "Accepted" row
   appeared after the intent's timestamp. It is a suggestion only — confirm on LeetCode
   yourself before choosing 2 or 3.
2. **Mark resolved** — appends `resolved-by-user:` to the intent record (audit trail;
   records are never edited in place). Choose this only after you have verified on site.
3. **Re-submit** — re-enters that one problem through the *full* normal gates: preview,
   confirmation mode, rate limit, dedupe, compile check. It never bypasses confirmation
   and never clicks without the gate.

Until an intent is resolved, every generated report keeps it under **Interrupted /
needs attention**, and the run that owns it will not silently retry it.

---

## 12. Security considerations during distribution

1. **Checksums always:** publish `SHA256SUMS.txt` with every artifact; users verify before
   install (README shows the one-liner: `sha256sum -c SHA256SUMS.txt` / `Get-FileHash` /
   `shasum -a 256`).
2. **HTTPS only:** artifacts are served over HTTPS from the release channel (§9); never
   HTTP, never ad-hoc links in chat without checksums.
3. **Signing:** MVP ships unsigned with honest warnings (§7); prioritize Apple Developer ID +
   notarization and Windows code signing when budget allows (ADR-015 — owner decision, OQ-8).
4. **Clean artifacts:** packaging input contains only production classes/resources — test
   fixtures, canary values, and dev configs must never enter the jar (verify with
   `jar tf` spot-check in the release checklist); no `.env`/profile/logs in any archive.
5. **Reproducibility:** release builds run from the tagged commit with documented commands
   (§4–§5) so third parties can audit that the binary matches the source.
6. **Dependency hygiene:** pin versions; run the dependency audit before each release
   (ADR-023 / TESTING SEC-10); upgrade deliberately, not silently.
7. **No credentials anywhere in the pipeline:** CI uses no secrets (ADR-022); maintainers
   never commit their browser profiles or journals; release machines are ordinary dev
   machines with no stored LeetCode secrets for the tool itself.
8. **Integrity of the trust channel:** publish from the maintainer's own accounts only;
   treat unexpected "update" requests outside §6/ADR-016 as suspicious; report path for
   vulnerabilities = repo issue or maintainer email (state it in README).
9. **Honest communication:** release notes repeat the unofficial-tool disclaimer
   (PROJECT_BRIEF §13.1) so recipients understand LeetCode's Terms remain their
   responsibility to review (OQ-6).
