package com.leetmd.automation.pages;

import com.leetmd.automation.session.AuthManager;
import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * READ-ONLY view of a problem's recent submissions list (TASKS P8-2). Used to suggest whether an
 * interrupted submission landed. This class NEVER clicks anything on the page — no submit, no row
 * expansion beyond reading text, no reactions. A source-level + fixture click-counter audit pins
 * that property.
 */
public final class SubmissionsPage {

  private SubmissionsPage() {}

  /** One row of the submissions table (raw text as rendered). */
  public record RecentSubmission(String text) {}

  /**
   * Opens {@code submissionsUrl} and reads the recent-submission rows.
   *
   * @throws ChallengeDetectedException a challenge is showing — stop (ADR-018)
   * @throws PageInteractionException navigation failure, or the user is not signed in
   */
  public static List<RecentSubmission> recent(Page page, String submissionsUrl, Duration timeout)
      throws PageInteractionException, ChallengeDetectedException {
    try {
      page.navigate(submissionsUrl, new Page.NavigateOptions().setTimeout(timeout.toMillis()));
    } catch (RuntimeException e) {
      throw new PageInteractionException(
          "Navigation to " + submissionsUrl + " failed: " + e.getMessage(), e);
    }
    if (PageSupport.anyPresent(page, Selectors.CHALLENGE)) {
      throw new ChallengeDetectedException(
          "Security challenge on the submissions page — read-only check stopped (ADR-018).");
    }
    if (AuthManager.detect(page) != AuthState.AUTHENTICATED) {
      throw new PageInteractionException(
          "Not signed in — the submissions list requires a session (read-only check aborted).");
    }
    Locator rows = PageSupport.firstPresent(page, Selectors.SUBMISSIONS_ROWS, timeout);
    if (rows == null) {
      // authenticated but no rows at all → empty list (legitimate: no submissions yet)
      return List.of();
    }
    List<RecentSubmission> out = new ArrayList<>();
    Locator all = page.locator(Selectors.SUBMISSIONS_ROWS.get(0));
    int n = Math.min(all.count(), 20); // cap: enough to suggest, never unbounded
    for (int i = 0; i < n; i++) {
      try {
        String text = all.nth(i).evaluate("el => el.textContent").toString().trim();
        if (!text.isEmpty()) {
          out.add(new RecentSubmission(text));
        }
      } catch (RuntimeException e) {
        // row vanished mid-read (refresh) — keep what we have
        break;
      }
    }
    return List.copyOf(out);
  }

  /**
   * Convenience: does any recent row suggest the submission landed (a terminal, non-failure
   * verdict)? Suggestion only — the user still decides (FR-15).
   */
  public static boolean suggestsLanded(List<RecentSubmission> rows) {
    return rows.stream()
        .map(r -> r.text())
        .anyMatch(t -> t.toLowerCase(java.util.Locale.ROOT).contains("accepted"));
  }
}
