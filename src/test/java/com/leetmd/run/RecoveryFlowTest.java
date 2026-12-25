package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.persist.SubmissionJournal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Interrupted-run resolution (TASKS P8-2, FR-15): explicit confirmation required; re-submit
 * re-enters the FULL gated orchestrator — never a shortcut.
 */
class RecoveryFlowTest {

  @TempDir Path dir;

  private SubmissionJournal journal;

  @BeforeEach
  void setUp() throws Exception {
    journal = SubmissionJournal.openAt(dir.resolve("submissions.jsonl"));
  }

  private SubmissionJournal.JournalRecord danglingIntent() throws Exception {
    journal.append(
        SubmissionJournal.JournalRecord.intent(
            "r-int", "problems.md", "two-sum", "java", "ab12", 1));
    var rec = journal.scan();
    assertEquals(1, rec.danglingIntents().size());
    return rec.danglingIntents().get(0);
  }

  @Test
  void markResolvedClosesTheDanglingIntent() throws Exception {
    var intent = danglingIntent();
    RecoveryFlow.markResolved(journal, intent, Verdict.ACCEPTED, "checked the site — it landed");

    assertTrue(journal.scan().danglingIntents().isEmpty(), "pairing restored");
    var results =
        journal.readAll().stream().filter(r -> r.state() == SubmissionState.RESULT).toList();
    assertEquals(1, results.size());
    assertEquals(Verdict.ACCEPTED, results.get(0).verdict());
    assertTrue(results.get(0).note().contains("resolved-by-user"));
    assertTrue(results.get(0).note().contains("it landed"));
    assertEquals(1, results.get(0).attempt(), "same attempt closes the same intent");
  }

  @Test
  void resolutionRequiresExplicitConfirmationText() throws Exception {
    var intent = danglingIntent();
    assertThrows(
        IllegalArgumentException.class,
        () -> RecoveryFlow.markResolved(journal, intent, Verdict.ACCEPTED, "  "),
        "blank confirmation must be rejected — nothing resolves silently");
    assertEquals(1, journal.scan().danglingIntents().size(), "still dangling");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            RecoveryFlow.markResolved(
                journal,
                SubmissionJournal.JournalRecord.result(
                    "r", "m", "s", "java", "h", 1, Verdict.ACCEPTED, 1, null),
                Verdict.ACCEPTED,
                "x"),
        "only intents can be resolved");
  }

  @Test
  void resubmitPlanIsSingleProblemAndGateEnforced() throws Exception {
    var intent = danglingIntent();
    ProblemEntry entry =
        new ProblemEntry(
            0,
            "Two Sum",
            "two-sum",
            SlugResolver.Source.URL,
            "https://leetcode.com/problems/two-sum/",
            "java",
            "Java",
            "class Solution {}",
            "ab12",
            "Easy",
            "array",
            null,
            Map.of(),
            ProblemEntry.EntryStatus.OK);
    Manifest original = new Manifest("problems.md", Instant.now(), List.of(entry), List.of());
    Manifest plan = RecoveryFlow.resubmitPlan(original, "two-sum");
    assertEquals(1, plan.entries().size());

    // re-enter the FULL orchestrator: gate denial ⇒ zero submissions (FR-15)
    var gateDeny =
        new ConfirmationGate() {
          @Override
          public void confirmBatch(Manifest m) throws GateDeniedException {
            throw new GateDeniedException("user declined re-submit");
          }

          @Override
          public void confirmProblem(ProblemEntry e) throws GateDeniedException {
            throw new GateDeniedException("user declined re-submit");
          }
        };
    var driver = new RunOrchestratorTest.FakeDriver();
    RunOrchestrator orch =
        new RunOrchestrator(
            plan,
            RunConfig.defaults(),
            journal,
            driver,
            gateDeny,
            new RunControl(),
            e -> {},
            "r-resubmit",
            "problems.md",
            new RateLimiter(RunConfig.defaults()),
            ms -> {});
    RunSummary summary = orch.run();
    assertEquals(RunSummary.RunOutcome.ABORTED_GATE_DENIED, summary.outcome());
    assertTrue(driver.submittedSlugs.isEmpty(), "gate must block the re-submit too");
    assertFalse(
        journal.readAll().stream()
            .anyMatch(r -> "r-resubmit".equals(r.runId()) && r.state() == SubmissionState.RESULT),
        "no result without passing the gate");

    // gate approval ⇒ goes through the normal intent→submit path
    var driver2 = new RunOrchestratorTest.FakeDriver();
    RunOrchestrator orch2 =
        new RunOrchestrator(
            plan,
            RunConfig.defaults(),
            journal,
            driver2,
            ConfirmationGate.AUTO_APPROVE,
            new RunControl(),
            e -> {},
            "r-resubmit2",
            "problems.md",
            new RateLimiter(RunConfig.defaults()),
            ms -> {});
    RunSummary summary2 = orch2.run();
    assertEquals(1, summary2.submitted(), "with approval the full flow runs");
    // the NEW run's own intent→result pairing holds; the pre-existing dangling record from
    // this test's setup is untouched (resolution is per-record, never automatic)
    long newIntents =
        journal.readAll().stream()
            .filter(r -> "r-resubmit2".equals(r.runId()))
            .filter(r -> r.state() == SubmissionState.INTENT_RECORDED)
            .count();
    long newResults =
        journal.readAll().stream()
            .filter(r -> "r-resubmit2".equals(r.runId()))
            .filter(r -> r.state() == SubmissionState.RESULT)
            .count();
    assertEquals(1, newIntents);
    assertEquals(1, newResults);
  }

  @Test
  void resubmitPlanRejectsNonOkEntries() {
    ProblemEntry bad =
        new ProblemEntry(
            0,
            "X",
            "x-y",
            SlugResolver.Source.URL,
            "https://leetcode.com/problems/x-y/",
            "java",
            "Java",
            "c",
            "h",
            "Easy",
            null,
            null,
            Map.of(),
            ProblemEntry.EntryStatus.INVALID);
    Manifest m = new Manifest("problems.md", Instant.now(), List.of(bad), List.of());
    assertThrows(IllegalArgumentException.class, () -> RecoveryFlow.resubmitPlan(m, "x-y"));
    assertThrows(IllegalArgumentException.class, () -> RecoveryFlow.resubmitPlan(m, "nope"));
  }

  @Test
  void actionDescriptionsExistForEveryAction() {
    for (SubmissionJournal.ResolutionAction a : SubmissionJournal.ResolutionAction.values()) {
      String d = RecoveryFlow.describe(a);
      assertTrue(d != null && d.length() > 10, "description for " + a);
    }
    assertEquals(4, SubmissionJournal.ResolutionAction.values().length);
  }
}
