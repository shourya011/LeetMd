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
 * ignores in-progress texts ("Pending", "Judging", …) until a terminal verdict text is observed
 * on two consecutive polls (stability guard vs. a stale verdict still showing from a prior Run),
 * or the timeout returns blank — blank maps to SUBMISSION_FAILED via {@code VerdictReader}.
 *
 * <p>Verdict lookup tries the {@code Selectors.VERDICT} candidates first (fixtures), then falls
 * back to a live text scan: the smallest visible element containing a terminal verdict phrase
 * ("Accepted", "Wrong Answer", …). Live LeetCode exposes no stable verdict selector (the {@code
 * data-e2e} candidates are fixture guesses), so the scan is what makes real runs detectable —
 * without it, Accepted submissions timed out after 120 s and were misreported as Submission
 * Failed (live run, 2026-12-25).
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
    // Stability guard: a terminal text must be seen on two consecutive polls. Right after the
    // submit click the panel can briefly still show the previous Run's verdict ("Accepted"
    // from run-before-submit) — returning that instantly would misreport the submission.
    String lastTerminal = null;
    while (true) {
      String text = currentVerdictText(page);
      if (text != null && !text.isBlank() && !isInProgress(text)) {
        if (text.equals(lastTerminal)) {
          return text; // stable across consecutive polls -> the submit's own verdict
        }
        lastTerminal = text;
      } else {
        lastTerminal = null;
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
   * out a visibility timeout on every poll. When no {@code Selectors.VERDICT} candidate yields
   * text (the live page), falls back to {@link #scanPageForVerdictText}.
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
    return scanPageForVerdictText(page);
  }

  /**
   * Live-page verdict scan: the shortest visible element text (≤200 chars, outside the editor /
   * code blocks) containing a terminal verdict phrase, or null. Shortest wins so a verdict tab
   * or heading ("Accepted") beats any large container that merely contains it. Case-sensitive
   * phrases avoid matching lowercase prose mentions in the problem description.
   */
  private static String scanPageForVerdictText(Page page) {
    try {
      Object v = page.evaluate(VERDICT_SCAN_JS);
      if (v == null) {
        return null;
      }
      String text = v.toString().trim();
      return text.isEmpty() ? null : text;
    } catch (RuntimeException e) {
      return null; // page mid-navigation — next poll retries
    }
  }

  private static final String VERDICT_SCAN_JS =
      """
      () => {
        const phrases = ['Accepted', 'Wrong Answer', 'Time Limit Exceeded', 'Memory Limit Exceeded', 'Runtime Error', 'Compilation Error', 'Compile Error', 'Output Limit Exceeded', 'Internal Error'];
        let best = null;
        const els = document.querySelectorAll('div, span, p, h1, h2, h3, h4, h5, li, button');
        for (const el of els) {
          if (el.closest && el.closest('.monaco-editor, .CodeMirror, pre, textarea')) continue;
          const t = (el.textContent || '').trim();
          if (!t || t.length > 200) continue;
          let hit = false;
          for (const p of phrases) { if (t.includes(p)) { hit = true; break; } }
          if (!hit) continue;
          if (!el.getClientRects || el.getClientRects().length === 0) continue;
          const cs = window.getComputedStyle(el);
          if (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
          if (best === null || t.length < best.length) best = t;
        }
        return best;
      }
      """;

  private static void sleepQuietly(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
