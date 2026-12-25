package com.leetmd.run;

import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import java.util.List;

/**
 * Aggregated outcome of one run — input for the final report (Phase 8/9) and the on-screen summary.
 * Built by the orchestrator; contains no secrets (slug/state/verdict/note only).
 */
public record RunSummary(
    String runId,
    RunOutcome outcome,
    List<Item> items,
    int submitted,
    int accepted,
    int skipped,
    int interrupted,
    String message) {

  /** How the run as a whole ended. */
  public enum RunOutcome {
    COMPLETED,
    PAUSED_BY_FAILURE_LIMIT,
    PAUSED_BY_USER,
    CANCELLED,
    ABORTED_GATE_DENIED,
    ABORTED_AUTH_TIMEOUT,
    LIMIT_REACHED
  }

  /** Per-problem row. */
  public record Item(String slug, RunState state, Verdict verdict, String note) {}

  public boolean hasInterruptions() {
    return interrupted > 0;
  }
}
