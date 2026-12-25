package com.leetmd.automation.session;

import com.leetmd.automation.pages.PageSupport;
import com.leetmd.automation.pages.Selectors;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Login-state detection (TASKS P5-1, ADR-019-style conservative approach).
 *
 * <p>Rules:
 *
 * <ul>
 *   <li>Values are never read for display/logging — only presence/emptiness of the {@code
 *       LEETCODE_SESSION} cookie name matters, plus visible DOM markers.
 *   <li>AUTHENTICATED = session cookie present AND no visible signed-out control. A specific
 *       signed-in avatar selector is deliberately NOT required (the old BOTH-signals rule caused
 *       false "please sign in" prompts after a real login — see Selectors.LOGGED_IN, unverified).
 *   <li>A visible signed-out control → ANONYMOUS (wins over a lingering cookie).
 *   <li>A visible challenge / Cloudflare interstitial wins over everything → CHALLENGE_SUSPECTED.
 * </ul>
 *
 * <p>DOM markers are fixture-verified; live LeetCode mapping is OQ-004 (Selectors javadoc).
 */
public final class AuthManager {

  /** Cookie name LeetCode uses for its session (public knowledge; value never touched). */
  public static final String SESSION_COOKIE = "LEETCODE_SESSION";

  private AuthManager() {}

  /** Detects the current state for the page's origin. Never throws. */
  public static AuthState detect(Page page) {
    if (isChallengePage(page)) {
      return AuthState.CHALLENGE_SUSPECTED;
    }
    // A visible signed-out control is the strongest "not authenticated" signal: it wins even when a
    // stale session cookie lingers (e.g. just logged out elsewhere). This is what stopped the old
    // "still asks me to sign in after I logged in" bug from producing a false ANONYMOUS.
    if (PageSupport.anyPresent(page, Selectors.LOGGED_OUT)) {
      return AuthState.ANONYMOUS;
    }
    // The LeetCode session cookie is authoritative. Present + no sign-in control => authenticated.
    // We deliberately do NOT require a specific avatar/username selector: that selector was
    // unverified against the live site (OQ-004) and routinely mismatched, so a real login was
    // never detected. Requiring only the cookie is robust — the name is public knowledge, the value
    // is never read. A logged-in LeetCode page has the cookie and shows no "Sign in" button.
    if (hasSessionCookie(page)) {
      return AuthState.AUTHENTICATED;
    }
    return AuthState.ANONYMOUS;
  }

  /**
   * Presence check only: looks for a non-empty LEETCODE_SESSION cookie in the context (origin
   * independent). The persistent profile is dedicated to LeetCode, so any such cookie is the user's
   * session. The value is deliberately not retained or logged.
   */
  static boolean hasSessionCookie(Page page) {
    try {
      BrowserContext ctx = page.context();
      return ctx.cookies().stream()
          .anyMatch(c -> SESSION_COOKIE.equals(c.name) && c.value != null && !c.value.isEmpty());
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * True when the page is a security/Cloudflare interstitial. Detection is passive: title text,
   * body text, and a few high-signal markers — never interaction (ADR-018). Cloudflare must be
   * reported and handed to the human, NOT treated as "logged out".
   */
  static boolean isChallengePage(Page page) {
    try {
      if (PageSupport.anyPresent(page, Selectors.CHALLENGE)) {
        return true;
      }
      String title = safeTitle(page);
      if (title != null) {
        String low = title.toLowerCase(java.util.Locale.ROOT);
        if (CHALLENGE_TITLES.stream().anyMatch(low::contains)) {
          return true;
        }
      }
      String body = page.textContent("body");
      if (body != null) {
        String low = body.toLowerCase(java.util.Locale.ROOT);
        if (CHALLENGE_TEXTS.stream().anyMatch(low::contains)) {
          return true;
        }
      }
      return false;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static String safeTitle(Page page) {
    try {
      return page.title();
    } catch (RuntimeException e) {
      return null;
    }
  }

  /** Cloudflare/managed-challenge page titles (substring, case-insensitive). */
  private static final List<String> CHALLENGE_TITLES =
      List.of(
          "just a moment", "attention required", "verify you are human", "checking your browser");

  /** Cloudflare/managed-challenge body phrases (substring, case-insensitive). */
  private static final List<String> CHALLENGE_TEXTS =
      List.of(
          "checking if the site connection is secure",
          "verify you are human",
          "please wait while we verify",
          "checking your browser before accessing");

  /**
   * Polls {@link #detect} until AUTHENTICATED or timeout (used while the human logs in manually). A
   * challenge detected while waiting stops the wait immediately.
   *
   * @return final state — ANONYMOUS if the timeout elapsed
   */
  public static AuthState awaitAuthenticated(Page page, Duration timeout, Duration pollInterval) {
    Supplier<AuthState> check = () -> detect(page);
    long deadline = System.nanoTime() + timeout.toNanos();
    while (System.nanoTime() < deadline) {
      AuthState state = check.get();
      if (state == AuthState.AUTHENTICATED || state == AuthState.CHALLENGE_SUSPECTED) {
        return state;
      }
      try {
        Thread.sleep(pollInterval.toMillis());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return AuthState.ANONYMOUS;
      }
    }
    return detect(page);
  }
}
