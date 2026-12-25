package com.leetmd.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.SubmitUncertainException;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.persist.SubmissionJournal;
import com.leetmd.run.ConfirmationGate;
import com.leetmd.run.RunEvent;
import com.leetmd.run.RunSummary;
import com.leetmd.run.SubmissionDriver;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * RunSession drives a real orchestrator with a fixture driver (TASKS P9-2): controls + progress
 * events flow end-to-end, and cancelling mid-run leaves a consistent journal.
 */
class RunSessionTest {

  @TempDir Path tmp;

  /** The worker thread opens/closes the journal itself (single-writer rule, P7-2). */
  private Supplier<SubmissionJournal> journalOpener() {
    Path path = tmp.resolve("submissions.jsonl");
    return () -> {
      try {
        return SubmissionJournal.openAt(path);
      } catch (java.io.IOException e) {
        throw new java.io.UncheckedIOException(e);
      }
    };
  }

  /** Always-succeeds fixture driver; optionally blocks inside the verdict wait. */
  static final class OkDriver implements SubmissionDriver {
    private final CountDownLatch enteredVerdict;
    private final CountDownLatch releaseVerdict;
    private final CountDownLatch enteredSignal;

    OkDriver() {
      this(null, null, null);
    }

    OkDriver(
        CountDownLatch enteredVerdict,
        CountDownLatch releaseVerdict,
        CountDownLatch enteredSignal) {
      this.enteredVerdict = enteredVerdict;
      this.releaseVerdict = releaseVerdict;
      this.enteredSignal = enteredSignal;
    }

    @Override
    public AuthState detectAuth() {
      return AuthState.AUTHENTICATED;
    }

    @Override
    public void openAuthLanding(String url) {
      // no-op: test double
    }

    @Override
    public AuthState waitForLogin(Duration timeout) {
      return AuthState.AUTHENTICATED;
    }

    @Override
    public boolean awaitChallengeCleared(Duration timeout) {
      return true;
    }

    @Override
    public void openProblem(String url) {}

    @Override
    public void selectLanguage(String languageLabel) {}

    @Override
    public void insertCode(String code) {}

    @Override
    public String runCode(Duration timeout) {
      return "";
    }

    @Override
    public void submit() throws SubmitUncertainException {}

    @Override
    public String awaitVerdictText(Duration pollInterval, Duration timeout)
        throws PageInteractionException {
      if (enteredVerdict != null) {
        enteredVerdict.countDown();
        try {
          if (!releaseVerdict.await(10, TimeUnit.SECONDS)) {
            throw new PageInteractionException("verdict latch never released");
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new PageInteractionException("interrupted while waiting for verdict", e);
        }
      }
      if (enteredSignal != null) {
        enteredSignal.countDown();
      }
      return "Accepted";
    }

    @Override
    public void close() {}
  }

  private static RunConfig fastConfig() {
    // no delay, no jitter, no retries needed — the session test is about wiring, not pacing
    return new RunConfig(
        false, RunConfig.ConfirmationMode.NONE, 0, 0, 50, 3, 1, List.of(1), 10, 1_000L, 600, 30);
  }

  private static Manifest manifest() {
    return new Manifest(
        "problems.md",
        Instant.parse("2026-12-24T00:00:00Z"),
        List.of(ok(0, "two-sum"), ok(1, "valid-parentheses")),
        List.of());
  }

  private static ProblemEntry ok(int idx, String slug) {
    return new ProblemEntry(
        idx,
        "Title " + slug,
        slug,
        SlugResolver.Source.URL,
        "https://leetcode.com/problems/" + slug + "/",
        "java",
        "Java",
        "class Solution {}",
        "sha-" + slug,
        "Easy",
        "array",
        null,
        Map.of(),
        ProblemEntry.EntryStatus.OK);
  }

  @Test
  void fullFixtureRunFlowsThroughSessionIntoProgressAndJournal() throws Exception {
    RunSession session =
        new RunSession(
            manifest(),
            fastConfig(),
            journalOpener(),
            new OkDriver(),
            ConfirmationGate.AUTO_APPROVE,
            "r-session-1",
            "problems.md",
            null);
    session.start();
    RunSummary summary = session.await(20_000);

    assertNotNull(summary, "run must finish within timeout");
    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(2, summary.submitted());

    // progress model received the per-problem states
    assertEquals(2, session.progress().getRowCount());
    assertEquals(RunState.RESULT, session.progress().stateOf("two-sum"));
    assertEquals(RunState.RESULT, session.progress().stateOf("valid-parentheses"));
    assertTrue(session.progress().currentStep().length() > 0);

    // recorder saw the lifecycle events the UI/report consume
    assertTrue(session.recorder().contains(RunEvent.Type.RUN_STARTED, ""));
    assertTrue(session.recorder().contains(RunEvent.Type.RUN_COMPLETED, ""));

    // journal: intent + result per problem, nothing else (worker closed it — reopen for reading)
    try (SubmissionJournal journal = journalOpener().get()) {
      List<SubmissionJournal.JournalRecord> records = journal.readAll();
      assertEquals(4, records.size());
      assertEquals(0, journal.scan().interrupted().size(), "no dangling intents after a clean run");
    }
  }

  @Test
  void cancelMidRunLeavesAConsistentJournal() throws Exception {
    CountDownLatch inVerdict = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    OkDriver driver = new OkDriver(inVerdict, release, null);

    RunSession session =
        new RunSession(
            manifest(),
            fastConfig(),
            journalOpener(),
            driver,
            ConfirmationGate.AUTO_APPROVE,
            "r-session-cancel",
            "problems.md",
            null);
    session.start();

    // wait until problem 1 is awaiting its verdict (the blocking point)
    long deadline = System.currentTimeMillis() + 10_000;
    while (System.currentTimeMillis() < deadline
        && session.progress().stateOf("two-sum") != RunState.AWAITING_RESULT) {
      Thread.sleep(10);
    }
    assertEquals(RunState.AWAITING_RESULT, session.progress().stateOf("two-sum"));

    session.control().cancel();
    release.countDown();

    RunSummary summary = session.await(20_000);
    assertNotNull(summary);
    assertEquals(RunSummary.RunOutcome.CANCELLED, summary.outcome());

    // journal consistency: problem 1 has its records (intent [+result]), problem 2 has NONE
    try (SubmissionJournal journal = journalOpener().get()) {
      List<SubmissionJournal.JournalRecord> records = journal.readAll();
      long p1 = records.stream().filter(r -> r.slug().equals("two-sum")).count();
      long p2 = records.stream().filter(r -> r.slug().equals("valid-parentheses")).count();
      assertTrue(p1 == 1 || p1 == 2, "problem 1 records: " + p1);
      assertEquals(0, p2, "cancelled before problem 2 — no records for it");
      summary.items().stream()
          .filter(i -> i.slug().equals("valid-parentheses"))
          .forEach(i -> assertEquals(RunState.PLANNED, i.state(), "never started"));

      // recovery scan agrees with the raw records (dangling only if intent-only)
      var recovery = journal.scan();
      assertEquals(p1, recovery.totalRecords());
      assertEquals(p1 == 1 ? 1 : 0, recovery.interrupted().size());
    }

    // and the cancelled control stays cancelled for the panel
    assertTrue(session.control().isCancelled());
    assertTrue(session.recorder().contains(RunEvent.Type.RUN_CANCELLED, ""));
  }
}
