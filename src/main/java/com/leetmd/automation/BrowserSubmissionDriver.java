package com.leetmd.automation;

import com.leetmd.automation.pages.EditorPage;
import com.leetmd.automation.pages.ProblemPage;
import com.leetmd.automation.pages.ResultPage;
import com.leetmd.automation.session.AuthManager;
import com.leetmd.automation.session.AuthState;
import com.leetmd.automation.session.BrowserSession;
import com.leetmd.automation.session.ChallengeHandover;
import com.leetmd.automation.session.LoginFlow;
import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.leetmd.core.error.SubmitUncertainException;
import com.leetmd.run.SubmissionDriver;
import com.microsoft.playwright.Page;
import java.time.Duration;

/**
 * Production {@link SubmissionDriver}: sequences the page objects over the persistent browser
 * session. Contains no gate/journal/rate logic — that lives in the orchestrator (§3).
 */
public final class BrowserSubmissionDriver implements SubmissionDriver {

  private final BrowserSession session;
  private final Duration pageTimeout;

  public BrowserSubmissionDriver(BrowserSession session, Duration pageTimeout) {
    this.session = session;
    this.pageTimeout = pageTimeout;
  }

  private Page page() throws PageInteractionException {
    try {
      return session.page();
    } catch (Exception e) {
      throw new PageInteractionException("Browser not available: " + e.getMessage(), e);
    }
  }

  @Override
  public AuthState detectAuth() {
    try {
      return AuthManager.detect(session.page());
    } catch (Exception e) {
      return AuthState.ANONYMOUS;
    }
  }

  @Override
  public void openAuthLanding(String url) throws PageInteractionException {
    try {
      session.page().navigate(url, new Page.NavigateOptions().setTimeout(pageTimeout.toMillis()));
    } catch (Exception e) {
      throw new PageInteractionException(
          "Failed to open login landing " + url + ": " + e.getMessage(), e);
    }
  }

  @Override
  public AuthState waitForLogin(Duration timeout) {
    Page p;
    try {
      p = session.page();
    } catch (Exception e) {
      return AuthState.ANONYMOUS;
    }
    if (AuthManager.detect(p) == AuthState.AUTHENTICATED) {
      return AuthState.AUTHENTICATED;
    }
    LoginFlow.Result r =
        LoginFlow.waitForLogin(p, timeout, Duration.ofSeconds(2), LoginFlow.LOG_ONLY);
    return r.finalState();
  }

  @Override
  public boolean awaitChallengeCleared(Duration timeout) {
    try {
      return ChallengeHandover.awaitCleared(session.page(), timeout, Duration.ofSeconds(2));
    } catch (Exception e) {
      return false;
    }
  }

  @Override
  public void openProblem(String url)
      throws PageInteractionException, ProblemNotFoundException, ChallengeDetectedException {
    ProblemPage.open(page(), url, pageTimeout);
  }

  @Override
  public void selectLanguage(String languageLabel) throws PageInteractionException {
    EditorPage.selectLanguage(page(), languageLabel, pageTimeout);
  }

  @Override
  public void insertCode(String code) throws PageInteractionException {
    EditorPage.insertCode(page(), code, pageTimeout);
  }

  @Override
  public String runCode(Duration timeout) throws PageInteractionException {
    return ResultPage.runCode(page(), pageTimeout, timeout);
  }

  @Override
  public void submit() throws PageInteractionException, SubmitUncertainException {
    ResultPage.clickSubmit(page(), pageTimeout);
  }

  @Override
  public String awaitVerdictText(Duration pollInterval, Duration timeout)
      throws PageInteractionException {
    return ResultPage.awaitVerdictText(page(), pollInterval, timeout);
  }

  @Override
  public void close() {
    session.close();
  }
}
