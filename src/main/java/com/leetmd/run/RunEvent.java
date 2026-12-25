package com.leetmd.run;

import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;

/**
 * One transition/notification from the orchestrator (ARCHITECTURE §2 control plane). The UI
 * marshals these to the EDT; tests assert on them directly. Carries no secrets — slug, states,
 * verdict labels, and short human messages only.
 */
public record RunEvent(Type type, String slug, RunState state, Verdict verdict, String message) {

  public enum Type {
    RUN_STARTED,
    PROBLEM_STATE,
    PROBLEM_FINISHED,
    RUN_PAUSED,
    RUN_RESUMED,
    RUN_CANCELLED,
    RUN_COMPLETED,
    AUTH_NEEDED,
    AUTH_OK,
    CHALLENGE_DETECTED,
    CHALLENGE_CLEARED,
    WARNING
  }

  public static RunEvent of(Type type, String message) {
    return new RunEvent(type, null, null, null, message);
  }

  public static RunEvent state(String slug, RunState state) {
    return new RunEvent(Type.PROBLEM_STATE, slug, state, null, null);
  }

  public static RunEvent finished(String slug, RunState state, Verdict verdict, String message) {
    return new RunEvent(Type.PROBLEM_FINISHED, slug, state, verdict, message);
  }
}
