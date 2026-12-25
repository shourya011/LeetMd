package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.persist.SubmissionJournal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Typed event stream order for a full run (TASKS P8-5): the UI and report accumulator rely on this
 * exact sequence.
 */
class EventOrderTest {

  @TempDir Path dir;
  private SubmissionJournal journal;

  @BeforeEach
  void setUp() throws Exception {
    journal = SubmissionJournal.openAt(dir.resolve("submissions.jsonl"));
  }

  @AfterEach
  void tearDown() {
    journal.close();
  }

  private static ProblemEntry entry(int idx, String slug) {
    return new ProblemEntry(
        idx,
        "T " + slug,
        slug,
        SlugResolver.Source.URL,
        "https://leetcode.com/problems/" + slug + "/",
        "java",
        "Java",
        "class Solution {}",
        "sha-" + slug,
        "Easy",
        null,
        null,
        Map.of(),
        ProblemEntry.EntryStatus.OK);
  }

  @Test
  void fullRunEmitsCanonicalEventOrder() throws Exception {
    Manifest manifest =
        new Manifest(
            "problems.md",
            Instant.now(),
            List.of(entry(0, "two-sum"), entry(1, "three-sum")),
            List.of());
    EventRecorder recorder = new EventRecorder();
    var driver = new RunOrchestratorTest.FakeDriver();
    RunConfig cfg =
        new RunConfig(
            false,
            RunConfig.ConfirmationMode.NONE,
            0,
            0,
            50,
            3,
            3,
            List.of(5, 15),
            120,
            1500L,
            600,
            30);
    RunOrchestrator orch =
        new RunOrchestrator(
            manifest,
            cfg,
            journal,
            driver,
            ConfirmationGate.AUTO_APPROVE,
            new RunControl(),
            recorder,
            "r-events",
            "problems.md",
            new RateLimiter(cfg),
            ms -> {});
    RunSummary summary = orch.run();
    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());

    List<RunEvent> events = recorder.snapshot();

    // envelope: started first, completed last
    assertEquals(RunEvent.Type.RUN_STARTED, events.get(0).type());
    assertEquals(RunEvent.Type.RUN_COMPLETED, events.get(events.size() - 1).type());

    // canonical per-problem state order (runBeforeSubmit=false)
    List<RunState> canonical =
        List.of(
            RunState.PLANNED,
            RunState.NAVIGATING,
            RunState.LANGUAGE_SELECT,
            RunState.CODE_INSERTED,
            RunState.INTENT_RECORDED,
            RunState.SUBMITTING,
            RunState.AWAITING_RESULT,
            RunState.RESULT);
    for (String slug : List.of("two-sum", "three-sum")) {
      List<RunState> observed =
          events.stream()
              .filter(e -> slug.equals(e.slug()))
              .filter(e -> e.type() == RunEvent.Type.PROBLEM_STATE)
              .map(RunEvent::state)
              .toList();
      assertEquals(canonical, observed, "state order for " + slug);
    }

    // finished events carry the verdict, right after the RESULT state
    int resultIdx = events.indexOf(RunEvent.state("two-sum", RunState.RESULT));
    RunEvent finished = events.get(resultIdx + 1);
    assertEquals(RunEvent.Type.PROBLEM_FINISHED, finished.type());
    assertEquals(Verdict.ACCEPTED, finished.verdict());
    assertEquals(RunState.RESULT, finished.state());

    // recorder aggregates for the progress UI
    assertEquals(2, recorder.latestStates().size());
    assertEquals(RunState.RESULT, recorder.latestStates().get("three-sum"));
    assertEquals(16, recorder.count(RunEvent.Type.PROBLEM_STATE), "8 states × 2 problems");
    assertEquals(2, recorder.count(RunEvent.Type.PROBLEM_FINISHED));
    assertEquals(1, recorder.count(RunEvent.Type.RUN_STARTED));
    assertTrue(recorder.contains(RunEvent.Type.RUN_COMPLETED, "COMPLETED"));
  }

  @Test
  void recorderSupportsResetAndSnapshotsAreImmutable() {
    EventRecorder r = new EventRecorder();
    r.onEvent(RunEvent.of(RunEvent.Type.RUN_STARTED, "x"));
    assertEquals(1, r.snapshot().size());
    assertThrowsUnsupported(() -> r.snapshot().add(RunEvent.of(RunEvent.Type.WARNING, "y")));
    r.reset();
    assertEquals(0, r.snapshot().size());
  }

  private static void assertThrowsUnsupported(Runnable action) {
    try {
      action.run();
      throw new AssertionError("snapshot must be immutable");
    } catch (UnsupportedOperationException expected) {
      // ok
    }
  }
}
