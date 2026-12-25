package com.leetmd.automation.pages;

import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.SubmitUncertainException;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.time.Duration;
import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * Run/submit/verdict interactions (TASKS P7-1/P7-3/P7-4).
 *
 * <p>{@link #awaitVerdictText} polls the verdict area (default 1.5 s / 120 s from RunConfig) and
 * ignores in-progress texts ("Pending", "Judging", …) until a terminal verdict appears or the
 * timeout returns blank — blank maps to SUBMISSION_FAILED via {@code VerdictReader}.
 */
public final class ResultPage {

  private ResultPage() {}

  /** Sleep seam for fake-clock tests. */
  interface Sleeper {
    void sleep(long millis) throws InterruptedException;
  }

  private static final Sleeper REAL_SLEEP =
      ms -> {
        if (ms > 0) {
          Thread.sleep(ms);
        }
      };

  /** Clicks Run and returns the run output text (empty when nothing appeared in time). */
  public static String runCode(Page page, Duration clickTimeout, Duration waitTimeout)
      throws PageInteractionException {
    Locator run =
        PageSupport.requirePresent(page, Selectors.RUN_BUTTON, clickTimeout, "Run button");
    try {
      run.click();
    } catch (RuntimeException e) {
      throw new PageInteractionException("Run click failed: " + e.getMessage(), e);
    }
    long deadline = System.nanoTime() + waitTimeout.toNanos();
    while (System.nanoTime() < deadline) {
      String text = currentVerdictText(page);
      if (text != null && !text.isBlank() && !isInProgress(text)) {
        return text;
      }
      sleepQuietly(250);
    }
    return currentVerdictText(page) == null ? "" : currentVerdictText(page);
  }

  /**
   * The submit click (P7-3). Selector resolution failure is a definite no-click → {@link
   * PageInteractionException}; any failure DURING the click dispatch is ambiguous → {@link
   * SubmitUncertainException} (never a blind retry — §8.1).
   */
  public static void clickSubmit(Page page, Duration clickTimeout)
      throws PageInteractionException, SubmitUncertainException {
    Locator submit;
    try {
      submit =
          PageSupport.requirePresent(page, Selectors.SUBMIT_BUTTON, clickTimeout, "Submit button");
    } catch (PageInteractionException e) {
      throw e; // definite: button never existed → no click happened
    }
    try {
      submit.click();
    } catch (RuntimeException e) {
      throw new SubmitUncertainException(
          "Submit click outcome unknown (dispatch interrupted): " + e.getMessage(), e);
    }
  }

  /** Polls until a terminal verdict text appears; blank string = polling timeout. */
  public static String awaitVerdictText(Page page, Duration pollInterval, Duration timeout)
      throws PageInteractionException {
    return awaitVerdictText(page, pollInterval, timeout, System::nanoTime, REAL_SLEEP);
  }

  /** Test seam: injectable clock + sleeper (TASKS P7-4 fake-clock acceptance). */
  static String awaitVerdictText(
      Page page, Duration pollInterval, Duration timeout, LongSupplier nanoTime, Sleeper sleeper)
      throws PageInteractionException {
    long deadline = nanoTime.getAsLong() + timeout.toNanos();
    while (true) {
      String text = currentVerdictText(page);
      if (text != null && !text.isBlank() && !isInProgress(text)) {
        return text;
      }
      if (nanoTime.getAsLong() >= deadline) {
        return ""; // timeout → VerdictReader maps blank to SUBMISSION_FAILED
      }
      try {
        sleeper.sleep(pollInterval.toMillis());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return "";
      }
    }
  }

  /** True for judge texts that are still working (never a terminal verdict). */
  static boolean isInProgress(String text) {
    String t = text.toLowerCase(Locale.ROOT);
    return t.contains("pending")
        || t.contains("judging")
        || t.contains("running")
        || t.contains("compiling")
        || t.contains("starting")
        || t.contains("…")
        || t.contains("...");
  }

  /**
   * Current verdict-area text, null when no verdict element exists. Uses {@code textContent} via
   * evaluate (not innerText) so an empty, zero-height status box reads instantly instead of waiting
   * out a visibility timeout on every poll.
   */
  static String currentVerdictText(Page page) {
    for (String sel : Selectors.VERDICT) {
      Locator area = page.locator(sel).first();
      try {
        if (area.count() > 0) {
          Object t = area.evaluate("el => el.textContent");
          String text = t == null ? "" : t.toString().trim();
          if (!text.isEmpty()) {
            return text;
          }
        }
      } catch (RuntimeException ignored) {
        // element mid-replacement — try the next candidate
      }
    }
    return null;
  }

  private static void sleepQuietly(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
