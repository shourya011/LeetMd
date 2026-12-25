package com.leetmd.automation.pages;

import java.util.List;

/**
 * DOM selector candidates for each LeetMd interaction point.
 *
 * <p><b>IMPORTANT — verification status:</b> the {@code [data-e2e=...]} candidates mirror
 * LeetCode's known frontend conventions but have been verified ONLY against local fixture pages
 * (TESTING.md M-IDs). Live-site verification is OQ-001/OQ-004 (P0-2, requires a real account).
 * Update this list after that manual checklist; every consumer resolves candidates in order, so
 * adding/removing candidates is a one-line change.
 */
public final class Selectors {

  private Selectors() {}

  /** Problem title — presence proves the problem page rendered (absent on 404). */
  public static final List<String> PROBLEM_TITLE =
      List.of("[data-e2e='problem-title']", "[data-cy='question-title']", "#question-title");

  /** Signed-in markers (any one → logged-in DOM signal). */
  public static final List<String> LOGGED_IN =
      List.of("[data-e2e='user-avatar']", "[data-e2e='nav-user']", ".avatar");

  /** Signed-out markers. */
  public static final List<String> LOGGED_OUT =
      List.of("[data-e2e='login-button']", "a[href*='/accounts/login']");

  /** CAPTCHA/challenge containers — presence halts automation (never bypassed). */
  public static final List<String> CHALLENGE =
      List.of("[data-e2e='captcha']", "#challenge-form", ".cf-chl", "#cf-challenge-running");

  /** Language dropdown trigger. */
  public static final List<String> LANG_DROPDOWN =
      List.of(
          "[data-e2e='lang-select']",
          "select[data-e2e='lang-select']",
          ".ant-select-selector",
          "[data-testid='language-select']",
          "[aria-label='Select language' i]",
          "div[role='combobox']",
          "button[aria-haspopup='listbox']");

  /**
   * Code editor surface (textarea-based candidates first; Monaco candidates need the
   * value-extraction ladder of ADR-010 when live verification happens).
   */
  public static final List<String> EDITOR =
      List.of(
          "textarea[data-e2e='code-editor']",
          "#editor",
          ".monaco-editor textarea",
          ".CodeMirror textarea",
          "textarea");

  /** Run Code button. */
  public static final List<String> RUN_BUTTON =
      List.of("[data-e2e='run-code']", "button:has-text('Run Code')");

  /** Submit button. */
  public static final List<String> SUBMIT_BUTTON =
      List.of("[data-e2e='submit-code']", "button:has-text('Submit')");

  /** Verdict/status element populated after run/submit. */
  public static final List<String> VERDICT =
      List.of("[data-e2e='submission-status']", "[data-e2e='verdict']", "#submission-status");

  /** Recent-submission rows on the submissions list page (READ-ONLY usage only). */
  public static final List<String> SUBMISSIONS_ROWS =
      List.of("[data-e2e='submission-row']", "table.submissions-table tbody tr");
}
