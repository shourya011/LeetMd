package com.leetmd.run;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;

/**
 * User confirmation gates (ADR-012 / TASKS P7-3). BATCH confirms once before the run, PER_PROBLEM
 * before every problem, NONE skips (only reachable by explicit user setting). A denial throws
 * {@link GateDeniedException} — the run aborts with ZERO submissions.
 */
public interface ConfirmationGate {

  /** Thrown when the user declines a confirmation prompt. */
  class GateDeniedException extends Exception {
    public GateDeniedException(String message) {
      super(message);
    }
  }

  /** Called once before the first problem (BATCH mode). */
  void confirmBatch(Manifest manifest) throws GateDeniedException;

  /** Called before each problem (PER_PROBLEM mode). */
  void confirmProblem(ProblemEntry entry) throws GateDeniedException;

  /** Gate that always approves (test double / NONE mode). */
  ConfirmationGate AUTO_APPROVE =
      new ConfirmationGate() {
        @Override
        public void confirmBatch(Manifest manifest) {}

        @Override
        public void confirmProblem(ProblemEntry entry) {}
      };
}
