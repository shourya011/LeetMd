package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import com.leetmd.run.RunEvent;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Progress rows for the run screen (TASKS P9-2): event → row mapping, step line, ordering. */
class RunProgressModelTest {

  @Test
  void problemEventsBuildRowsInFirstSeenOrder() {
    RunProgressModel model = new RunProgressModel();
    model.onEvent(RunEvent.of(RunEvent.Type.RUN_STARTED, "Run r-1 started"));
    assertEquals(0, model.getRowCount(), "run-level events create no rows");

    model.onEvent(RunEvent.state("two-sum", RunState.NAVIGATING));
    model.onEvent(RunEvent.state("valid-parentheses", RunState.PLANNED));
    model.onEvent(RunEvent.state("two-sum", RunState.RESULT));

    assertEquals(2, model.getRowCount());
    assertEquals(0, model.indexOfSlug("two-sum"));
    assertEquals(1, model.indexOfSlug("valid-parentheses"));
    assertEquals(RunState.RESULT, model.stateOf("two-sum"));
    assertEquals(RunState.PLANNED, model.stateOf("valid-parentheses"));
  }

  @Test
  void finishedEventFillsVerdictAndNote() {
    RunProgressModel model = new RunProgressModel();
    model.onEvent(RunEvent.state("two-sum", RunState.RESULT));
    model.onEvent(RunEvent.finished("two-sum", RunState.RESULT, Verdict.ACCEPTED, "8421 ms"));

    RunProgressModel.Row row = model.snapshot().get(0);
    assertEquals(Verdict.ACCEPTED, row.verdict());
    assertEquals("8421 ms", row.note());
    assertEquals("Accepted", model.getValueAt(0, 3));
    assertEquals("8421 ms", model.getValueAt(0, 4));
    assertTrue(model.currentStep().contains("two-sum"), model.currentStep());
  }

  @Test
  void lifecycleEventsDriveTheStepLineOnly() {
    RunProgressModel model = new RunProgressModel();
    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "sign in"));
    assertTrue(model.currentStep().contains("sign in"), model.currentStep());
    model.onEvent(RunEvent.of(RunEvent.Type.CHALLENGE_DETECTED, "challenge"));
    assertTrue(model.currentStep().contains("challenge"), model.currentStep());
    model.onEvent(RunEvent.of(RunEvent.Type.RUN_PAUSED, null));
    assertEquals("Paused", model.currentStep());
    model.onEvent(RunEvent.of(RunEvent.Type.RUN_CANCELLED, null));
    assertEquals("Cancelled", model.currentStep());
    assertEquals(0, model.getRowCount());
    assertNull(model.stateOf("anything"));
  }

  @Test
  void authEventsDriveTheAuthPhaseTimeline() {
    RunProgressModel model = new RunProgressModel();
    assertEquals(RunProgressModel.AuthPhase.NONE, model.authPhase());

    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "sign in"));
    assertEquals(RunProgressModel.AuthPhase.WAITING, model.authPhase());
    long firstSince = model.authSinceMillis();
    assertTrue(firstSince > 0);

    // duplicate AUTH_NEEDED must not restart the countdown
    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "sign in again"));
    assertEquals(firstSince, model.authSinceMillis());

    model.onEvent(RunEvent.of(RunEvent.Type.CHALLENGE_DETECTED, "challenge"));
    assertEquals(RunProgressModel.AuthPhase.CHALLENGE, model.authPhase());

    model.onEvent(RunEvent.of(RunEvent.Type.CHALLENGE_CLEARED, "cleared"));
    assertEquals(RunProgressModel.AuthPhase.WAITING, model.authPhase());
    assertTrue(model.authSinceMillis() >= firstSince);

    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_OK, "in"));
    assertEquals(RunProgressModel.AuthPhase.SIGNED_IN, model.authPhase());

    // a new run resets the phase
    model.onEvent(RunEvent.of(RunEvent.Type.RUN_STARTED, "next"));
    assertEquals(RunProgressModel.AuthPhase.NONE, model.authPhase());
  }

  @Test
  void noteSurvivesStateOnlyUpdates() {
    RunProgressModel model = new RunProgressModel();
    model.onEvent(RunEvent.finished("two-sum", RunState.RESULT, Verdict.ACCEPTED, "8421 ms"));
    model.onEvent(
        RunEvent.state("two-sum", RunState.RESULT)); // later state ping keeps verdict/note
    List<RunProgressModel.Row> rows = model.snapshot();
    assertEquals(1, rows.size());
    assertEquals(Verdict.ACCEPTED, rows.get(0).verdict());
    assertEquals("8421 ms", rows.get(0).note());
  }
}
