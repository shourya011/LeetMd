package com.leetmd.automation.pages;

import com.leetmd.automation.session.AuthManager;
import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Problem page flow (TASKS P5-3 + P5-4): navigate → challenge check → problem-title wait. Challenge
 * detection happens BEFORE the title wait because challenge pages may render any content (ADR-018:
 * stop and hand over, never bypass).
 */
public final class ProblemPage {

  private ProblemPage() {}

  /**
   * Opens the problem URL and waits until the problem page has actually loaded.
   *
   * <p>Load is proven by the title <b>or</b> by structural controls that only exist on a loaded
   * problem page (code editor, Run Code button). The {@code PROBLEM_TITLE} selectors are unverified
   * against live LeetCode (OQ-004) — requiring them alone misreported perfectly valid pages (e.g.
   * {@code /problems/two-sum/}) as "Problem Not Found". A real HTTP 404 still fails fast as
   * not-found, and a challenge/Cloudflare page appearing at any point during the wait fails as
   * {@link ChallengeDetectedException} (pause for the human), never as not-found.
   *
   * @return the title element if it matched, otherwise the editor element proving the page loaded
   * @throws PageInteractionException navigation failure
   * @throws ChallengeDetectedException a challenge/Cloudflare page is displayed (must stop)
   * @throws ProblemNotFoundException HTTP 404, or no problem content appeared within the timeout
   */
  public static Locator open(Page page, String url, Duration timeout)
      throws PageInteractionException, ChallengeDetectedException, ProblemNotFoundException {
    Response response;
    try {
      response = page.navigate(url, new Page.NavigateOptions().setTimeout(timeout.toMillis()));
    } catch (RuntimeException e) {
      throw new PageInteractionException("Navigation to " + url + " failed: " + e.getMessage(), e);
    }
    if (response != null && response.status() == 404) {
      throw new ProblemNotFoundException(
          "No problem title appeared at " + url + " — server returned HTTP 404 (unknown slug).");
    }
    AtomicBoolean challengeSeen = new AtomicBoolean(false);
    boolean ready =
        PageSupport.waitUntil(
            () -> {
              if (PageSupport.anyPresent(page, Selectors.CHALLENGE)
                  || AuthManager.detect(page) == AuthState.CHALLENGE_SUSPECTED) {
                challengeSeen.set(true);
                return true;
              }
              return PageSupport.anyPresent(page, Selectors.PROBLEM_TITLE)
                  || PageSupport.anyPresent(page, Selectors.EDITOR)
                  || PageSupport.anyPresent(page, Selectors.RUN_BUTTON);
            },
            timeout);
    if (challengeSeen.get()) {
      throw new ChallengeDetectedException(
          "A security challenge (CAPTCHA/Cloudflare) is displayed at "
              + url
              + ". Automation stopped — complete the challenge manually in the browser window, "
              + "then retry. LeetMd never bypasses platform security checks.");
    }
    if (!ready) {
      throw new ProblemNotFoundException(
          "No problem title appeared at "
              + url
              + " within "
              + timeout.toMillis()
              + "ms (final URL: "
              + PageSupport.safeUrl(page)
              + ", page title: '"
              + safeTitle(page)
              + "'). The slug may not exist (404), the page may be blocked (Cloudflare/sign-in), "
              + "or LeetCode's layout changed — update Selectors after re-running the manual "
              + "checklist (TESTING.md M-IDs) if the URL is known to be valid.");
    }
    Locator title = PageSupport.firstPresent(page, Selectors.PROBLEM_TITLE, Duration.ofMillis(200));
    if (title == null) {
      // Loaded page, but the guessed title selectors don't match live markup. The editor
      // locator is the load proof; later steps (language/code) resolve their own candidates.
      Locator editor = PageSupport.firstPresent(page, Selectors.EDITOR, Duration.ofMillis(200));
      return editor != null ? editor : page.locator("body").first();
    }
    try {
      if (title.innerText() == null || title.innerText().isBlank()) {
        throw new PageInteractionException(
            "Problem title element at "
                + url
                + " is empty — layout changed or page still hydrating; refusing to continue.");
      }
    } catch (PageInteractionException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new PageInteractionException(
          "Problem title at " + url + " became unreachable: " + e.getMessage(), e);
    }
    return title;
  }

  private static String safeTitle(Page page) {
    try {
      String t = page.title();
      return t == null ? "" : t.trim();
    } catch (RuntimeException e) {
      return "";
    }
  }

  /** Visible title text (trimmed, first line) — for previews and diagnostics. */
  public static String titleText(Page page) {
    Locator t = PageSupport.firstPresent(page, Selectors.PROBLEM_TITLE, Duration.ofSeconds(2));
    if (t == null) {
      return "";
    }
    try {
      String text = t.innerText();
      return text.lines().findFirst().orElse("").trim();
    } catch (RuntimeException e) {
      return "";
    }
  }
}
