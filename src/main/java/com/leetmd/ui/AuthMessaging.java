package com.leetmd.ui;

/**
 * User-facing auth/challenge copy (TASKS P9-4, ADR-018). Kept as pure functions so the wording —
 * especially the honesty rules (never auto-solve, never submit without you) — is testable without a
 * display.
 */
public final class AuthMessaging {

  private AuthMessaging() {}

  /** Banner while the run waits for the human to sign in; {@code remainingMillis} counts down. */
  public static String loginWaitBanner(long remainingMillis) {
    return "Sign in to LeetCode in the browser window… waiting ("
        + RunPanel.formatElapsed(Math.max(0, remainingMillis))
        + " left)";
  }

  /** Full challenge instructions (shown once as a dialog, ADR-018). */
  public static String challengeInstructions() {
    return """
        LeetCode is asking a human to complete a security challenge.

        • Complete it yourself in the browser window — the app waits and never tries to solve it.
        • Automation stays paused until the page clears on its own.
        • If it does not clear, close the app, solve it in your normal browser, then start again.

        Nothing is submitted while a challenge is showing.""";
  }

  /** Short banner line while a challenge is up. */
  public static String challengeBanner() {
    return "Security challenge detected — complete it in the browser window (automation paused)";
  }

  /**
   * What to tell the user when the login wait ran out. The run aborts with zero submissions — say
   * exactly that, plus the way forward.
   */
  public static String timeoutNextSteps(int authWaitSeconds) {
    return "Login wait expired after "
        + authWaitSeconds
        + "s — nothing was submitted. Next steps: (1) sign in to LeetCode in the browser window, "
        + "(2) press Start to begin a new run. Your Markdown plan is unchanged.";
  }
}
