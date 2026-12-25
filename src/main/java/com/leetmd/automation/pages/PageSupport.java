package com.leetmd.automation.pages;

import com.leetmd.core.error.PageInteractionException;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Low-level page helpers shared by every page object: candidate-selector resolution, bounded
 * polling waits, and pre-submit sanity checks. Nothing here ever clicks — callers decide.
 */
public final class PageSupport {

  private static final long POLL_MS = 150;

  private PageSupport() {}

  /**
   * Returns the first candidate selector that matches a visible element, or empty after {@code
   * timeout}. Polls so slow DOMs (hydration) are tolerated.
   */
  public static Locator firstPresent(Page page, List<String> candidates, Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (true) {
      for (String sel : candidates) {
        Locator loc = page.locator(sel).first();
        if (isVisible(loc)) {
          return loc;
        }
      }
      if (System.nanoTime() >= deadline) {
        return null;
      }
      sleep(POLL_MS);
    }
  }

  /** Like {@link #firstPresent} but throws {@link PageInteractionException} when absent. */
  public static Locator requirePresent(
      Page page, List<String> candidates, Duration timeout, String what)
      throws PageInteractionException {
    Locator loc = firstPresent(page, candidates, timeout);
    if (loc == null) {
      throw new PageInteractionException(
          what
              + " not found within "
              + timeout.toMillis()
              + "ms. Tried selectors: "
              + candidates
              + " — page URL: "
              + safeUrl(page)
              + ". If the site layout changed, update Selectors after re-running the manual "
              + "checklist (TESTING.md M-IDs).");
    }
    return loc;
  }

  /** True when a locator exists and is visible right now (no waiting). */
  public static boolean isVisible(Locator loc) {
    try {
      return loc.count() > 0 && loc.first().isVisible();
    } catch (RuntimeException e) {
      return false;
    }
  }

  /** True when any of the candidates is currently visible. */
  public static boolean anyPresent(Page page, List<String> candidates) {
    for (String sel : candidates) {
      if (isVisible(page.locator(sel))) {
        return true;
      }
    }
    return false;
  }

  /** Bounded generic wait for a condition; false at deadline (never throws). */
  public static boolean waitUntil(Supplier<Boolean> condition, Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (System.nanoTime() < deadline) {
      try {
        if (Boolean.TRUE.equals(condition.get())) {
          return true;
        }
      } catch (RuntimeException ignored) {
        // transient DOM errors during navigation — keep polling until deadline
      }
      sleep(POLL_MS);
    }
    return false;
  }

  /** Best-effort page URL; never throws (used inside error messages). */
  public static String safeUrl(Page page) {
    try {
      return page.url();
    } catch (RuntimeException e) {
      return "<unavailable: " + e.getClass().getSimpleName() + ">";
    }
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
