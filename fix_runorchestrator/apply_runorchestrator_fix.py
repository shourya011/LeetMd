#!/usr/bin/env python3
"""
Idempotent, anchor-based fix for RunOrchestrator.run():
auto-navigate to LeetCode BEFORE the auth gate + initial-challenge handling.

WHY THIS EXISTS: exact whole-block string replacement loops forever when the
file was already (partially) changed or re-formatted (Spotless re-wraps lines).
This script never does whole-block replacement. It:
  1. checks each required piece by a short unique substring,
  2. inserts ONLY the missing pieces, anchored on single lines,
  3. is safe to run repeatedly (second run = no-op).

Usage:
  python3 apply_runorchestrator_fix.py [--check] [path/to/RunOrchestrator.java]
Exit code: 0 = all pieces present (or successfully applied), 1 = pieces missing in --check mode.
"""
import sys
from pathlib import Path

DEFAULT = "src/main/java/com/leetmd/run/RunOrchestrator.java"

PIECES = [
    ("P1 constant AUTH_LANDING_URL", "AUTH_LANDING_URL =", "String constant present"),
    ("P2 cancelled-before-start guard", "Cancelled before start", "early cancel check"),
    ("P3 hasBrowserWork guard opening", "boolean needsBrowserWork = hasBrowserWork();", "guard opening"),
    ("P4 auto-navigation openAuthLanding", "driver.openAuthLanding(AUTH_LANDING_URL)", "navigation call"),
    ("P5 initial-challenge handling", "Security/Cloudflare challenge on open", "challenge-on-open block"),
    ("P6 hasBrowserWork guard closing", "} // needsBrowserWork", "guard closing brace"),
    ("P7 hasBrowserWork() method", "private boolean hasBrowserWork()", "helper method"),
]

CONSTANT = [
    "",
    "  /** Where the run opens the browser to (LeetCode). Automatic-navigation target for login. */",
    '  private static final String AUTH_LANDING_URL = "https://leetcode.com/";',
]

CANCELLED_GUARD = [
    "    // Cancelled before start => zero browser work (invariant covered by regression tests).",
    "    if (control.isCancelled()) {",
    '      emit(RunEvent.of(RunEvent.Type.RUN_CANCELLED, "Cancelled before start"));',
    '      return finish(RunSummary.RunOutcome.CANCELLED, "Cancelled before start");',
    "    }",
    "",
]

GUARD_AND_NAV = [
    "    // Only open/navigate/auth-gate when at least one entry will actually need the browser.",
    "    // All-skipped runs (invalid entries / already accepted in journal) must do no browser work.",
    "    boolean needsBrowserWork = hasBrowserWork();",
    "    if (needsBrowserWork) {",
    "      // Bring the browser to LeetCode BEFORE any auth check so the user lands on the real site",
    "      // (automatic navigation), cookie checks run against a valid origin, and any challenge is",
    "      // surfaced immediately. The per-problem loop still navigates to each problem afterwards.",
    "      try {",
    "        driver.openAuthLanding(AUTH_LANDING_URL);",
    "      } catch (PageInteractionException e) {",
    '        emit(RunEvent.of(RunEvent.Type.WARNING, "Could not open LeetCode: " + e.getMessage()));',
    "      }",
    "",
]

NAV_ONLY = [
    "      try {",
    "        driver.openAuthLanding(AUTH_LANDING_URL);",
    "      } catch (PageInteractionException e) {",
    '        emit(RunEvent.of(RunEvent.Type.WARNING, "Could not open LeetCode: " + e.getMessage()));',
    "      }",
    "",
]

CHALLENGE_ON_OPEN = [
    "      if (auth == AuthState.CHALLENGE_SUSPECTED) {",
    "        emit(",
    "            RunEvent.of(",
    "                RunEvent.Type.CHALLENGE_DETECTED,",
    '                "Security/Cloudflare challenge on open - solve it in the browser window"));',
    "        if (!driver.awaitChallengeCleared(config.authWaitTimeout())) {",
    "          return finish(",
    "              RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT,",
    '              "Security challenge not cleared within " + config.authWaitTimeout().toSeconds() + "s");',
    "        }",
    "        auth = driver.detectAuth();",
    "      }",
]

GUARD_CLOSE = ["    } // needsBrowserWork", ""]

HAS_BROWSER_WORK = [
    "  /**",
    "   * True if at least one entry will need the browser (status OK and not already accepted). Mirrors",
    "   * the pre-navigation skip checks in processProblem so all-skipped runs do zero browser work.",
    "   */",
    "  private boolean hasBrowserWork() {",
    "    for (ProblemEntry entry : manifest.entries()) {",
    "      if (entry.status() != ProblemEntry.EntryStatus.OK) {",
    "        continue;",
    "      }",
    '      String key = entry.slug() + "|" + entry.codeSha256();',
    "      if (acceptedThisRun.contains(key)) {",
    "        continue;",
    "      }",
    "      if (config.dedupeWindowDays() > 0 && entry.codeSha256() != null) {",
    "        try {",
    "          Instant since = Instant.now().minusSeconds(config.dedupeWindowDays() * 86400L);",
    "          boolean prior =",
    "              journal.acceptedWithin(entry.slug(), since).stream()",
    "                  .anyMatch(r -> entry.codeSha256().equals(r.codeSha256()));",
    "          if (prior) {",
    "            continue;",
    "          }",
    "        } catch (Exception e) {",
    '          // Dedupe check failure is treated as "needs browser" - processProblem will warn again.',
    "          return true;",
    "        }",
    "      }",
    "      return true;",
    "    }",
    "    return false;",
    "  }",
    "",
]


def find_line(lines, needle, start=0):
    for i in range(start, len(lines)):
        if needle in lines[i]:
            return i
    return -1


def insert_before(lines, idx, block):
    lines[idx:idx] = block


def insert_after(lines, idx, block):
    lines[idx + 1:idx + 1] = block


def main():
    args = [a for a in sys.argv[1:] if a != "--check"]
    check_only = "--check" in sys.argv[1:]
    path = Path(args[0]) if args else Path(DEFAULT)
    if not path.exists():
        print(f"ERROR: file not found: {path}")
        return 2
    text = path.read_text(encoding="utf-8")
    lines = text.splitlines()

    present = {}
    print(f"Checking {path} ...")
    for name, needle, desc in PIECES:
        ok = needle in text
        present[name] = ok
        print(f"  [{'PRESENT' if ok else 'MISSING'}] {name} ({desc})")

    # Prerequisite checks (RunOrchestrator alone will not compile without these)
    root = path
    for _ in range(14):  # walk up to repo root containing src/
        if (root / "src").is_dir():
            break
        root = root.parent
    for rel, label in [
        ("src/main/java/com/leetmd/run/SubmissionDriver.java", "SubmissionDriver.openAuthLanding"),
        ("src/main/java/com/leetmd/automation/BrowserSubmissionDriver.java", "BrowserSubmissionDriver.openAuthLanding"),
    ]:
        f = root / rel
        if f.exists():
            has = "openAuthLanding" in f.read_text(encoding="utf-8", errors="ignore")
            print(f"  [{'PRESENT' if has else 'MISSING'}] prerequisite: {label} in {rel}")
            if not has:
                print("    -> WARNING: add openAuthLanding to the interface + implementation first (see CLAUDE_PROMPT_v2).")
        else:
            print(f"  [SKIP] prerequisite check, file not found: {rel}")

    if check_only:
        all_ok = all(present.values())
        print("RESULT:", "ALL PRESENT - already applied, do NOT edit again." if all_ok else "MISSING pieces - run without --check to apply.")
        return 0 if all_ok else 1

    if all(present.values()):
        print("RESULT: ALREADY APPLIED - no changes made (idempotent no-op).")
        return 0

    # --- P1: constant after class declaration ---
    if not present[PIECES[0][0]]:
        idx = find_line(lines, "public final class RunOrchestrator {")
        if idx < 0:
            print("ERROR: class anchor not found"); return 2
        insert_after(lines, idx, CONSTANT)
        print("inserted P1 constant")

    # --- P7: hasBrowserWork() before processProblem ---
    if not present[PIECES[6][0]]:
        idx = find_line(lines, "private void processProblem(ProblemEntry entry)")
        if idx < 0:
            print("ERROR: processProblem anchor not found"); return 2
        insert_before(lines, idx, HAS_BROWSER_WORK)
        print("inserted P7 hasBrowserWork()")
        if "import java.time.Instant;" not in "\n".join(lines):
            di = find_line(lines, "import java.time.Duration;")
            if di >= 0:
                insert_after(lines, di, ["import java.time.Instant;"])
                print("inserted Instant import")

    # Anchor for auth gate: prefer the FR-06 comment, else first detectAuth() line in run()
    def auth_anchor():
        idx = find_line(lines, "login gate before any browser work")
        if idx < 0:
            idx = find_line(lines, "AuthState auth = driver.detectAuth();")
        return idx

    # --- P2: cancelled guard ---
    if not present[PIECES[1][0]]:
        idx = auth_anchor()
        if idx < 0:
            print("ERROR: auth anchor not found"); return 2
        insert_before(lines, idx, CANCELLED_GUARD)
        print("inserted P2 cancelled guard")

    # --- P3+P4: guard opening + navigation ---
    if not present[PIECES[2][0]] and not present[PIECES[3][0]]:
        idx = auth_anchor()
        if idx < 0:
            print("ERROR: auth anchor not found"); return 2
        insert_before(lines, idx, GUARD_AND_NAV)
        print("inserted P3+P4 guard + navigation")
    elif not present[PIECES[3][0]]:
        idx = auth_anchor()
        if idx < 0:
            print("ERROR: auth anchor not found"); return 2
        insert_before(lines, idx, NAV_ONLY)
        print("inserted P4 navigation only")
    elif not present[PIECES[2][0]]:
        print("WARNING: P4 present but P3 missing - partial state, inspect manually before continuing.")

    # --- P5: initial challenge handling after first detectAuth() in run() ---
    if not present[PIECES[4][0]]:
        idx = find_line(lines, "AuthState auth = driver.detectAuth();")
        if idx < 0:
            print("ERROR: detectAuth anchor not found"); return 2
        insert_after(lines, idx, CHALLENGE_ON_OPEN)
        print("inserted P5 challenge-on-open")

    # --- P6: guard closing before the per-problem for loop ---
    if not present[PIECES[5][0]]:
        idx = find_line(lines, "for (ProblemEntry entry : manifest.entries())")
        if idx < 0:
            print("ERROR: entry-loop anchor not found"); return 2
        insert_before(lines, idx, GUARD_CLOSE)
        print("inserted P6 guard closing")

    out = "\n".join(lines) + "\n"
    path.write_text(out, encoding="utf-8")
    print(f"Wrote {path}")
    print("NEXT: run  mvn -B test -Dtest=RunOrchestratorTest")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
