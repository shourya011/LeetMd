# PROMPT FOR CLAUDE — Fix LeetMd: no auto-navigation, Cloudflare misread, login never detected

> Paste everything below the line into Claude. It is self-contained: exact files, exact places,
> root causes, the exact fix (already designed + tested in this repo — re-apply/verify, do not
> redesign), regression tests, and safety rules that must not be broken.

---

You are working in the LeetMd codebase (Java 21, Maven, Playwright Java, Swing desktop app that
automates LeetCode submissions from a Markdown file).

## Reported symptoms (actual usage)

1. User uploads a `.md` file.
2. Chrome opens, but the app does **not** navigate to LeetCode automatically (blank page).
3. Cloudflare shows a troubleshooting / "Just a moment…" page.
4. User manually navigates and signs in.
5. After successful sign-in the app **still tells the user to sign in** (false login prompt loop).

## Safety rules — NON-NEGOTIABLE

- NEVER try to bypass/defeat/spoof/evade Cloudflare or any access control. Detect passively,
  pause, hand over to the human, resume. (ADR-018)
- NEVER read/print/export/log cookie **values**, passwords, or tokens. Presence-only checks on
  the cookie **name** are allowed (the name `LEETCODE_SESSION` is public knowledge).
- Do NOT submit anything to, or modify, a real LeetCode account while verifying. Use local HTML
  fixtures + a throwaway Playwright profile.
- Keep the `SubmissionJournal` single-writer invariant (FR-15): writer thread set at open,
  appends guarded. Do not weaken it.
- Keep the run layer browser-free: `com.leetmd.run` must depend only on `SubmissionDriver`.
- Do not renumber protected doc sections (TESTING §4/5/7/9/11/12/13, DEPLOYMENT §2/5/6/7/8/11.1).

---

## BUG 1 — No automatic navigation (Chrome opens on a blank page, auth wait starts there)

### Exact place

- `src/main/java/com/leetmd/automation/session/BrowserSession.java:66` — `launch()` creates the
  first page via `context.newPage()` → `about:blank`. **This is expected; it is NOT the bug.**
- `src/main/java/com/leetmd/app/AppWiring.java:88-94` — `startRun()` calls `browser.launch()`,
  builds `BrowserSubmissionDriver`, builds `RunSession`. Upload wiring is correct. **Not the bug.**
- **THE BUG:** `src/main/java/com/leetmd/run/RunOrchestrator.java`, method `run()`.
  BEFORE the fix, the login gate ran first:
  `AuthState auth = driver.detectAuth(); … driver.waitForLogin(…)` — and the first navigation,
  `driver.openProblem(problemUrl(entry))` (now line 328), only happened **later**, inside
  `processProblem()`, after the gate. So the app waited for login on `about:blank`, the cookie
  check ran against the wrong/no origin, and the user was never taken to LeetCode.

### Fix (exact)

1. `src/main/java/com/leetmd/run/SubmissionDriver.java:24` — add to the interface:

   ```java
   /** Opens the browser to the LeetCode login landing so the user can sign in (automatic navigation). */
   void openAuthLanding(String url) throws PageInteractionException;
   ```

2. `src/main/java/com/leetmd/automation/BrowserSubmissionDriver.java:51` — implement it
   (navigate the existing persistent-context page; same profile/session):

   ```java
   @Override
   public void openAuthLanding(String url) throws PageInteractionException {
     try {
       session.page().navigate(url, new Page.NavigateOptions().setTimeout(pageTimeout.toMillis()));
     } catch (Exception e) {
       throw new PageInteractionException(
           "Failed to open login landing " + url + ": " + e.getMessage(), e);
     }
   }
   ```

3. `src/main/java/com/leetmd/run/RunOrchestrator.java`:
   - Line 42: `private static final String AUTH_LANDING_URL = "https://leetcode.com/";`
   - Lines 146-149: early cancelled check → `finish(CANCELLED, …)` with **zero** driver calls.
   - Lines 154-155: `boolean needsBrowserWork = hasBrowserWork(); if (needsBrowserWork) { … }`
     (close the brace at line 197). All-skipped runs must do no browser work at all.
   - Line 160, **before** `driver.detectAuth()` (line 166):

     ```java
     try {
       driver.openAuthLanding(AUTH_LANDING_URL);
     } catch (PageInteractionException e) {
       emit(RunEvent.of(RunEvent.Type.WARNING, "Could not open LeetCode: " + e.getMessage()));
     }
     ```

   - `hasBrowserWork()` at line 243: true iff ≥1 entry is `EntryStatus.OK` and not already
     accepted in-run / in journal within the dedupe window (mirror the skip checks in
     `processProblem`).
   - Update **every** `SubmissionDriver` test double with a no-op/recorded `openAuthLanding`:
     `RunOrchestratorTest.FakeDriver`, `RunSessionTest.OkDriver`,
     `FullPipelineIntegrationTest.FakeBrowserDriver`.

### Why the guard matters (regression tests that caught a naive fix)

Unconditional navigation broke three invariants, all covered by tests:
`cancelBeforeStartMeansZeroWork` (RunOrchestratorTest:591),
`crossRunDedupeSkipsAlreadyAccepted` (:722),
`nonOkEntriesAreSkippedWithStatusNote` (:748) — cancelled / all-skipped runs must make
**zero** driver calls.

---

## BUG 2 — Login never detected after manual sign-in ("still asks me to sign in")

### Exact place

`src/main/java/com/leetmd/automation/session/AuthManager.java`, `detect(Page)` — BEFORE the fix:

```java
if (PageSupport.anyPresent(page, Selectors.CHALLENGE)) return CHALLENGE_SUSPECTED;
boolean domSignedIn = PageSupport.anyPresent(page, Selectors.LOGGED_IN);
boolean cookiePresent = hasSessionCookie(page);
if (domSignedIn && cookiePresent) return AUTHENTICATED;
return ANONYMOUS;
```

### Root causes (three compounding defects)

1. **Unverified avatar selector required.** `Selectors.LOGGED_IN`
   (`src/main/java/com/leetmd/automation/pages/Selectors.java:23`:
   `[data-e2e='user-avatar']`, `[data-e2e='nav-user']`, `.avatar`) were **guesses, never verified
   against live LeetCode** (OQ-004). On the real site they don't match → `domSignedIn` is false
   forever → real login always reads `ANONYMOUS` → infinite "please sign in" loop.
   The old fixture `problem.html?auth=in` was written to match the guess, so tests were green
   while production was broken (false confidence — do not repeat this pattern).
2. **Origin-fragile cookie check.** Old `hasSessionCookie` read `page.url()`, returned false on
   `about:blank`, and called `ctx.cookies(url)` — on a blank/wrong origin the session cookie is
   out of scope even in the same persistent profile.
3. **Checked before navigation** (Bug 1) — so even a correct detector ran on the wrong page.

### Fix (exact) — `AuthManager.java`

New contract at lines 36-54 (`detect`), 62-69 (`hasSessionCookie`):

```java
public static AuthState detect(Page page) {
  if (isChallengePage(page)) {
    return AuthState.CHALLENGE_SUSPECTED;
  }
  // Visible "Sign in" control = strongest signed-out signal; wins over a lingering cookie.
  if (PageSupport.anyPresent(page, Selectors.LOGGED_OUT)) {
    return AuthState.ANONYMOUS;
  }
  // Session cookie is authoritative. Do NOT require any avatar selector (see Bug 2.1).
  if (hasSessionCookie(page)) {
    return AuthState.AUTHENTICATED;
  }
  return AuthState.ANONYMOUS;
}

static boolean hasSessionCookie(Page page) {
  try {
    BrowserContext ctx = page.context();
    return ctx.cookies().stream()   // origin-independent: same persistent profile
        .anyMatch(c -> SESSION_COOKIE.equals(c.name) && c.value != null && !c.value.isEmpty());
  } catch (RuntimeException e) {
    return false;
  }
}
```

Notes:

- `Selectors.LOGGED_OUT` (Selectors.java:27) = `[data-e2e='login-button']`,
  `a[href*='/accounts/login']`. `PageSupport.anyPresent` checks **visibility**
  (`PageSupport.isVisible` ≈ `count()>0 && first().isVisible()`), so a hidden login button does
  not false-trigger. Keep that.
- `Selectors.LOGGED_IN` (line 23) is now unused by `detect`. Leave the constant (documented
  unverified, OQ-004) or deprecate it — do NOT reintroduce it as a requirement.
- Same profile is already correct and must stay: `AppWiring.java:84-88` passes
  `dirs.profileDir()` → `BrowserSession.LaunchSpec` → `launchPersistentContext(dir, …)`
  (BrowserSession.java:65). There is no session reset bug; do not add one.

---

## BUG 3 — Cloudflare interstitial misread as "logged out"

### Exact place

`Selectors.CHALLENGE` (Selectors.java:31) BEFORE the fix contained only fixture guesses
(`[data-e2e='captcha']`, `#challenge-form`, `iframe[src*='challenge']`,
`iframe[src*='turnstile']`). A real Cloudflare block page ("Just a moment… / Checking if the
site connection is secure") matched **none** of them, and a block page shows no session →
`detect` returned `ANONYMOUS` → app looped to the login prompt instead of pausing for the human.

### Fix (exact)

1. `Selectors.java:31-35` — challenge candidates become passive markers only:

   ```java
   public static final List<String> CHALLENGE =
       List.of("[data-e2e='captcha']", "#challenge-form", ".cf-chl", "#cf-challenge-running");
   ```

2. `AuthManager.isChallengePage(Page)` (lines 77-100) — passive title/body heuristics, never
   interaction:

   ```java
   static boolean isChallengePage(Page page) {
     try {
       if (PageSupport.anyPresent(page, Selectors.CHALLENGE)) return true;
       String title = safeTitle(page);
       if (title != null) {
         String low = title.toLowerCase(java.util.Locale.ROOT);
         if (CHALLENGE_TITLES.stream().anyMatch(low::contains)) return true;
       }
       String body = page.textContent("body");
       if (body != null) {
         String low = body.toLowerCase(java.util.Locale.ROOT);
         if (CHALLENGE_TEXTS.stream().anyMatch(low::contains)) return true;
       }
       return false;
     } catch (RuntimeException e) {
       return false;
     }
   }
   ```

   - `CHALLENGE_TITLES` (line 111): `"just a moment"`, `"attention required"`,
     `"verify you are human"`, `"checking your browser"`.
   - `CHALLENGE_TEXTS` (line 116): `"checking if the site connection is secure"`,
     `"verify you are human"`, `"please wait while we verify"`,
     `"checking your browser before accessing"`.

3. `RunOrchestrator.run()` lines 166-180 — handle a challenge **on open**, before the login wait:

   ```java
   AuthState auth = driver.detectAuth();
   if (auth == AuthState.CHALLENGE_SUSPECTED) {
     emit(RunEvent.of(RunEvent.Type.CHALLENGE_DETECTED,
         "Security/Cloudflare challenge on open — solve it in the browser window"));
     if (!driver.awaitChallengeCleared(config.authWaitTimeout())) {
       return finish(RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT,
           "Security challenge not cleared within " + config.authWaitTimeout().toSeconds() + "s");
     }
     auth = driver.detectAuth();
   }
   ```

   `awaitChallengeCleared` already exists: `BrowserSubmissionDriver.java:77` →
   `ChallengeHandover.awaitCleared` (polls `detect` until not `CHALLENGE_SUSPECTED`).
   Deadline → abort honestly. Never click/solve anything on the challenge page.

---

## Fixtures to add (`src/test/resources/fixtures/html/`) — realistic shapes, NOT app-matching guesses

- `league-logged-in.html` — username shown, **no** avatar selector, **no** Sign-in button.
  (This is the fixture that proves Bug 2 is fixed; the old `problem.html?auth=in` avatar was the trap.)
- `league-logged-out.html` — visible `<a href="/accounts/login/">Sign in</a>`, no session.
- `cloudflare.html` — `<title>Just a moment...</title>`, body
  "Checking if the site connection is secure … verify you are human … Please wait while we verify…",
  plus a `challenges.cloudflare.com` iframe. **Detection fixture only — never interacts with it.**

## Regression tests to add / keep (all must pass)

`AuthManagerTest` (`src/test/java/com/leetmd/automation/session/AuthManagerTest.java`):

- `visibleSignInControlIsAnonymousEvenWithCookie` (:53) — sign-in control wins over cookie.
- `cloudflareTitleAndBodyDetectedAsChallenge` (:148) — CF page → `CHALLENGE_SUSPECTED`, not ANONYMOUS.
- `loggedInWithoutAvatarMarkerIsAuthenticated` (:157) — **the core Bug-2 regression test**.
- `loggedOutWithSignInLinkIsAnonymousEvenWithCookie` (:171), `loggedOutWithoutCookieIsAnonymous` (:184).

`BrowserAuthFlowIntegrationTest` (NEW, real bundled Chromium + FixtureServer, throwaway profile):

- `openAuthLandingNavigatesAutomatically` (:58), `loggedOutDetectedBeforeManualLogin` (:69),
  `manualLoginIsDetectedWithoutFalseSignInPrompt` (:78), `cloudflareReportedAsChallengeNotSignIn` (:96),
  `awaitLoginCompletesAfterManualSignIn` (:105).

`RunOrchestratorTest` (`src/test/java/com/leetmd/run/RunOrchestratorTest.java`):

- `autoNavigatesToLeetCodeBeforeAuthAndProblemWork` (:653) — landing nav precedes problem nav.
- `initialChallengePausesUntilClearedThenResumes` (:674),
  `initialChallengeNotClearedAbortsWithoutSubmitting` (:689) — never submit behind a CF block.
  (FakeDriver was extended with an `authSequence` deque so `detectAuth()` can script
  CHALLENGE → AUTHENTICATED.)
- Keep green: `cancelBeforeStartMeansZeroWork` (:591), `authTimeoutAbortsWithoutBrowserWork` (:635),
  `crossRunDedupeSkipsAlreadyAccepted` (:722), `nonOkEntriesAreSkippedWithStatusNote` (:748).

## Verify (run these; report exact numbers)

```bash
mvn -B test -Dtest='AuthManagerTest,BrowserAuthFlowIntegrationTest,RunOrchestratorTest,RunSessionTest,FullPipelineIntegrationTest'
mvn -B verify   # expected after fix: 327 tests, 0 failures (was 315 before the 12 new tests)
```

Manual-checklist mapping (do on the user's machine, real Chrome, real account — do NOT claim
these passed unless you actually ran them):

- [ ] Upload `.md` → browser opens **and navigates to leetcode.com automatically**
- [ ] Signed-out landing → `AUTH_NEEDED` once → user signs in manually → detected `AUTHENTICATED`
      with **no repeated prompts**
- [ ] Cloudflare "Just a moment…" → `CHALLENGE_DETECTED`, human solves it, run resumes;
      if not cleared in time → honest `ABORTED_AUTH_TIMEOUT`, nothing submitted
- [ ] Re-run with same profile → session persisted, no login prompt
- [ ] Cancel before start / all entries skipped → browser does no work

## Investigation notes (already established — don't re-derive)

- Upload path is sound: `AppWiring.startRun` (AppWiring.java:84-105) → `browser.launch()` →
  `RunSession.start()` → `RunOrchestrator.run()`. The failure was ordering inside `run()`.
- `LoginFlow.waitForLogin` / `ChallengeHandover.awaitCleared` polling logic was sound; they were
  only as good as `AuthManager.detect` fed them. Fix `detect`, don't rewrite the pollers.
- Sandbox CI is headless Linux with bundled Chromium only — no system Chrome, no live LeetCode,
  no real account. Live-site selector verification remains OQ-004/P0-2 (manual, TESTING §12).
  Fixture-green ≠ live-green; report them separately.
