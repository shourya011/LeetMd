package com.leetmd.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.app.RunSession;
import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.SubmitUncertainException;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import com.leetmd.persist.ReportGenerator;
import com.leetmd.persist.SubmissionJournal;
import com.leetmd.run.ConfirmationGate;
import com.leetmd.run.RunEvent;
import com.leetmd.run.RunSummary;
import com.leetmd.run.SubmissionDriver;
import com.leetmd.ui.LoadPreview;
import com.leetmd.ui.SwingConfirmationGate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Fixture end-to-end suite (TASKS P10-2): parse → validate → fake-browser run → journal → report,
 * entirely offline. One happy path (incl. pause/resume + retry), one everything-fails path
 * (unrunnable file, driver that always breaks, denied gate) — nothing touches the network.
 */
class FullPipelineIntegrationTest {

  private static final Path FIXTURES = Path.of("src/test/resources/fixtures/md");

  @TempDir Path tmp;

  // ---------- fixture drivers ----------

  /** Offline stand-in for the browser: always accepts, optionally blocks in the verdict wait. */
  static class FakeBrowserDriver implements SubmissionDriver {
    private final CountDownLatch enteredVerdict;
    private final CountDownLatch releaseVerdict;

    FakeBrowserDriver() {
      this(null, null);
    }

    FakeBrowserDriver(CountDownLatch enteredVerdict, CountDownLatch releaseVerdict) {
      this.enteredVerdict = enteredVerdict;
      this.releaseVerdict = releaseVerdict;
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
    public void openProblem(String url)
        throws PageInteractionException,
            com.leetmd.core.error.ProblemNotFoundException,
            com.leetmd.core.error.ChallengeDetectedException {}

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
          throw new PageInteractionException("interrupted", e);
        }
      }
      return "Accepted";
    }

    @Override
    public void close() {}
  }

  /** Every navigation blows up — the run must fail honestly and submit NOTHING. */
  static final class BrokenBrowserDriver extends FakeBrowserDriver {
    @Override
    public void openProblem(String url) throws PageInteractionException {
      throw new PageInteractionException("fixture: navigation always fails");
    }
  }

  // ---------- helpers ----------

  private static RunConfig fastConfig() {
    return new RunConfig(
        false, RunConfig.ConfirmationMode.BATCH, 0, 0, 50, 3, 1, List.of(1), 10, 1_000L, 600, 30);
  }

  private java.util.function.Supplier<SubmissionJournal> journalOpener() {
    Path path = tmp.resolve("submissions.jsonl");
    return () -> {
      try {
        return SubmissionJournal.openAt(path);
      } catch (java.io.IOException e) {
        throw new java.io.UncheckedIOException(e);
      }
    };
  }

  private static RunSession session(
      Manifest manifest,
      java.util.function.Supplier<SubmissionJournal> journal,
      SubmissionDriver driver,
      ConfirmationGate gate,
      String runId) {
    return session(manifest, fastConfig(), journal, driver, gate, runId);
  }

  private static RunSession session(
      Manifest manifest,
      RunConfig config,
      java.util.function.Supplier<SubmissionJournal> journal,
      SubmissionDriver driver,
      ConfirmationGate gate,
      String runId) {
    return new RunSession(
        manifest, config, journal, driver, gate, runId, manifest.sourceFile(), null);
  }

  /** Same as {@link #fastConfig()} but with journal dedupe switched off (window = 0). */
  private static RunConfig noDedupeConfig() {
    return new RunConfig(
        false, RunConfig.ConfirmationMode.BATCH, 0, 0, 50, 3, 1, List.of(1), 10, 1_000L, 600, 0);
  }

  // ---------- scenario 1: happy path ----------

  @Test
  void happyPathParseRunJournalReportEndToEnd() throws Exception {
    // 1. parse + validate + preview (the P9-1 pipeline)
    LoadPreview.Result preview = LoadPreview.load(FIXTURES.resolve("valid-two-problem.md"));
    assertTrue(preview.loaded());
    assertTrue(preview.canStart());
    assertEquals(2, preview.rows().size());

    // 2. full run through the real session/orchestrator/gate with a fake browser
    var journal = journalOpener();
    RunSession run =
        session(
            preview.manifest(),
            journal,
            new FakeBrowserDriver(),
            new SwingConfirmationGate(msg -> true),
            "r-it-happy");
    run.start();
    RunSummary summary = run.await(30_000);

    assertNotNull(summary);
    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(2, summary.submitted());
    assertEquals(2, summary.accepted());
    assertEquals(RunState.RESULT, run.progress().stateOf("two-sum"));
    assertEquals(RunState.RESULT, run.progress().stateOf("valid-parentheses"));
    assertTrue(run.recorder().contains(RunEvent.Type.RUN_STARTED, ""));
    assertTrue(run.recorder().contains(RunEvent.Type.RUN_COMPLETED, ""));

    // 3. journal: intent+result pairs, zero dangling
    try (SubmissionJournal j = journal.get()) {
      List<SubmissionJournal.JournalRecord> records = j.readAll();
      assertEquals(4, records.size());
      assertEquals(
          2,
          records.stream()
              .filter(r -> r.state() == com.leetmd.core.model.SubmissionState.INTENT_RECORDED)
              .count());
      assertEquals(
          2,
          records.stream()
              .filter(r -> r.state() == com.leetmd.core.model.SubmissionState.RESULT)
              .count());
      assertEquals(0, j.scan().interrupted().size());
    }

    // 4. report from the very same journal
    try (SubmissionJournal j = journal.get()) {
      Path report =
          ReportGenerator.write(
              preview.manifest(), summary, fastConfig(), j, tmp.resolve("reports"));
      assertTrue(Files.isRegularFile(report));
      String text = Files.readString(report);
      assertTrue(text.contains("two-sum"), text);
      assertTrue(text.contains("valid-parentheses"), text);
      assertTrue(text.contains("Accepted"), text);
      assertTrue(text.contains("COMPLETED"), text);
    }
  }

  @Test
  void pauseAndResumeMidRunStillCompletes() throws Exception {
    LoadPreview.Result preview = LoadPreview.load(FIXTURES.resolve("valid-two-problem.md"));
    CountDownLatch inVerdict = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    var journal = journalOpener();
    RunSession run =
        session(
            preview.manifest(),
            journal,
            new FakeBrowserDriver(inVerdict, release),
            ConfirmationGate.AUTO_APPROVE,
            "r-it-pause");
    run.start();

    // wait until problem 1 is mid-submit, then pause (takes effect at the next boundary)
    long deadline = System.currentTimeMillis() + 10_000;
    while (System.currentTimeMillis() < deadline
        && run.progress().stateOf("two-sum") != RunState.AWAITING_RESULT) {
      Thread.sleep(10);
    }
    run.control().pause();
    release.countDown();

    // the run should sit paused before problem 2 — wait for the pause event, then resume
    deadline = System.currentTimeMillis() + 10_000;
    while (System.currentTimeMillis() < deadline
        && !run.recorder().contains(RunEvent.Type.RUN_PAUSED, "")) {
      Thread.sleep(10);
    }
    assertTrue(run.recorder().contains(RunEvent.Type.RUN_PAUSED, ""), "boundary pause observed");
    run.control().resume();

    RunSummary summary = run.await(30_000);
    assertNotNull(summary);
    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(2, summary.submitted(), "both problems ran after resume");
    assertTrue(run.recorder().contains(RunEvent.Type.RUN_RESUMED, ""));
    try (SubmissionJournal j = journal.get()) {
      assertEquals(4, j.readAll().size());
      assertEquals(0, j.scan().interrupted().size());
    }
  }

  @Test
  void retryStartsAFreshSecondRunOnTheSameJournal() throws Exception {
    LoadPreview.Result preview = LoadPreview.load(FIXTURES.resolve("valid-two-problem.md"));
    var journal = journalOpener();

    RunSession first =
        session(
            preview.manifest(),
            journal,
            new FakeBrowserDriver(),
            ConfirmationGate.AUTO_APPROVE,
            "r-it-retry-1");
    first.start();
    RunSummary s1 = first.await(30_000);
    assertNotNull(s1);
    assertEquals(RunSummary.RunOutcome.COMPLETED, s1.outcome());

    // "Retry" = a brand-new session over the same manifest + journal (the P9-2 wiring).
    // Both problems are already Accepted within the 30-day window → journal dedupe SKIPS
    // them (OQ-5, P8-3): honest, no duplicate submission, no new records.
    RunSession second =
        session(
            preview.manifest(),
            journal,
            new FakeBrowserDriver(),
            ConfirmationGate.AUTO_APPROVE,
            "r-it-retry-2");
    second.start();
    RunSummary s2 = second.await(30_000);
    assertNotNull(s2);
    assertEquals(RunSummary.RunOutcome.COMPLETED, s2.outcome());
    assertEquals(0, s2.submitted(), "dedupe must prevent a duplicate submission");
    s2.items()
        .forEach(
            i -> {
              assertEquals(RunState.SKIPPED, i.state(), i.slug());
              assertEquals(Verdict.ACCEPTED, i.verdict(), "skipped because already accepted");
            });
    try (SubmissionJournal j = journal.get()) {
      assertEquals(4, j.readAll().size(), "skipped run writes nothing new");
    }

    // with the dedupe window turned off the retry re-submits honestly as attempt 2
    RunSession third =
        session(
            preview.manifest(),
            noDedupeConfig(),
            journal,
            new FakeBrowserDriver(),
            ConfirmationGate.AUTO_APPROVE,
            "r-it-retry-3");
    third.start();
    RunSummary s3 = third.await(30_000);
    assertNotNull(s3);
    assertEquals(RunSummary.RunOutcome.COMPLETED, s3.outcome());
    assertEquals(2, s3.submitted());

    try (SubmissionJournal j = journal.get()) {
      List<SubmissionJournal.JournalRecord> records = j.readAll();
      assertEquals(8, records.size(), "4 records per real submission run");
      long thirdRunRecords = records.stream().filter(r -> "r-it-retry-3".equals(r.runId())).count();
      assertEquals(
          4,
          thirdRunRecords,
          "forced retry writes intent+result ×2 under its own runId (attempt stays in-run)");
      assertEquals(0, j.scan().interrupted().size());
    }
  }

  // ---------- scenario 2: everything fails ----------

  @Test
  void everythingFailsNeverSubmitsAndStillReportsHonestly() throws Exception {
    // (a) an unrunnable file never reaches a run at all
    Path brokenFile = tmp.resolve("broken.md");
    Files.writeString(brokenFile, "# Broken Problem\n\nLanguage: java\n");
    LoadPreview.Result broken = LoadPreview.load(brokenFile);
    assertTrue(broken.loaded());
    assertFalse(broken.canStart(), "no valid entry → Start stays disabled, zero work");

    // (b) valid file, but every navigation fails → honest failures, NOTHING journaled
    LoadPreview.Result preview = LoadPreview.load(FIXTURES.resolve("valid-two-problem.md"));
    var journal = journalOpener();
    RunSession run =
        session(
            preview.manifest(),
            journal,
            new BrokenBrowserDriver(),
            new SwingConfirmationGate(msg -> true),
            "r-it-broken");
    run.start();
    RunSummary summary = run.await(30_000);
    assertNotNull(summary);
    assertEquals(2, summary.items().size());
    summary
        .items()
        .forEach(
            i ->
                assertEquals(
                    RunState.FAILED_PRE_SUBMIT,
                    i.state(),
                    "navigation failure is a pre-submit failure: " + i.slug()));
    try (SubmissionJournal j = journal.get()) {
      assertEquals(0, j.readAll().size(), "no intent without a reachable problem → no submit");
      assertEquals(0, j.scan().interrupted().size());
    }

    // (c) the user declines the batch gate → abort with zero submissions
    RunSession denied =
        session(
            preview.manifest(),
            journalOpener(),
            new FakeBrowserDriver(),
            new SwingConfirmationGate(msg -> false),
            "r-it-denied");
    denied.start();
    RunSummary deniedSummary = denied.await(30_000);
    assertNotNull(deniedSummary);
    assertEquals(RunSummary.RunOutcome.ABORTED_GATE_DENIED, deniedSummary.outcome());
    try (SubmissionJournal j = journalOpener().get()) {
      assertEquals(0, j.readAll().size(), "gate denial happens before any intent");
    }

    // (d) the report still generates and tells the truth about the failures
    try (SubmissionJournal j = journalOpener().get()) {
      Path report =
          ReportGenerator.write(
              preview.manifest(), summary, fastConfig(), j, tmp.resolve("reports-fail"));
      String text = Files.readString(report);
      assertTrue(text.contains("FAILED_PRE_SUBMIT") || text.contains("not attempted"), text);
      assertFalse(text.contains("| Accepted |"), "a failed run must not claim Accepted");
    }
  }
}
