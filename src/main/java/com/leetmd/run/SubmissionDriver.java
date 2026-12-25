package com.leetmd.run;

import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.leetmd.core.error.SubmitUncertainException;
import java.time.Duration;

/**
 * Browser operations the orchestrator sequences (ARCHITECTURE §3: orchestrator drives the driver;
 * the driver contains no gate/journal/rate logic). The production implementation lives in {@code
 * automation}; tests use an in-memory double. No Playwright types leak through this interface — the
 * run layer stays browser-free.
 */
public interface SubmissionDriver extends AutoCloseable {

  /** Passive login-state check (presence-only, no values). */
  AuthState detectAuth();

  /**
   * Opens the browser to the LeetCode login landing so the user can sign in (automatic navigation).
   */
  void openAuthLanding(String url) throws PageInteractionException;

  /** Waits for the human to finish logging in (FR-06 — credentials never handled). */
  AuthState waitForLogin(Duration timeout);

  /** Waits for the human to clear a challenge; true when cleared (ADR-018). */
  boolean awaitChallengeCleared(Duration timeout);

  void openProblem(String url)
      throws PageInteractionException, ProblemNotFoundException, ChallengeDetectedException;

  void selectLanguage(String languageLabel) throws PageInteractionException;

  /** Inserts code with read-back verification (ADR-010). */
  void insertCode(String code) throws PageInteractionException;

  /** Optional pre-submit run; returns raw output text (empty = no output within timeout). */
  String runCode(Duration timeout) throws PageInteractionException;

  /**
   * The submit click. Called ONLY inside the atomic journal-intent → click window (§8.1).
   *
   * @throws SubmitUncertainException click sent but outcome unknown → INTERRUPTED path
   */
  void submit() throws PageInteractionException, SubmitUncertainException;

  /** Polls the verdict area; returns raw text, or blank on polling timeout. */
  String awaitVerdictText(Duration pollInterval, Duration timeout) throws PageInteractionException;

  @Override
  void close();
}
