package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.SubmitUncertainException;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.persist.SubmissionJournal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * RunOrchestrator transition-coverage + safety tests (TASKS P7-6, P7-3, P7-1) using an in-memory
 * driver double — no browser, deterministic sleeps, real fsynced journal.
 */
class RunOrchestratorTest {

  @TempDir Path dir;

  private SubmissionJournal journal;
  private final List<RunEvent> events = new ArrayList<>();
  private final RunControl control = new RunControl();
  private final AtomicLong fakeClock = new AtomicLong(0);

  @BeforeEach
  void setUp() throws Exception {
    events.clear();
    control.resume();
    journal = SubmissionJournal.openAt(dir.resolve("submissions.jsonl"));
  }

  @org.junit.jupiter.api.AfterEach
  void tearDown() {
    journal.close();
  }

  // ---------- test doubles ----------

  /** Scriptable driver: records calls, throws/returns per slug as configured. */
  static final class FakeDriver implements SubmissionDriver {
    final List<String> calls = new ArrayList<>();
    final List<String> submittedSlugs = new ArrayList<>();
    AuthState auth = AuthState.AUTHENTICATED;
    final java.util.Deque<AuthState> authSequence = new java.util.ArrayDeque<>();
    AuthState loginResult = AuthState.AUTHENTICATED;
    boolean challengeCleared = true;
    final Map<String, Deque<com.leetmd.core.error.LeetMdException>> openFailures = new HashMap<>();
    final Map<String, SubmitUncertainException> submitFailures = new HashMap<>();
    final Map<String, String> verdictTexts = new HashMap<>();
    final Map<String, Deque<String>> verdictQueue = new HashMap<>();
    final Map<String, String> runOutputs = new HashMap<>();
    int detectAuthCalls;

    @Override
    public AuthState detectAuth() {
      detectAuthCalls++;
      return authSequence.isEmpty() ? auth : authSequence.poll();
    }

    @Override
    public void openAuthLanding(String url) {
      calls.add("openAuthLanding:" + url);
    }

    @Override
    public AuthState waitForLogin(Duration timeout) {
      calls.add("waitForLogin");
      return loginResult;
    }

    @Override
    public boolean awaitChallengeCleared(Duration timeout) {
      calls.add("awaitChallengeCleared");
      return challengeCleared;
    }

    @Override
    public void openProblem(String url)
        throws PageInteractionException,
            com.leetmd.core.error.ProblemNotFoundException,
            com.leetmd.core.error.ChallengeDetectedException {
      calls.add("open:" + url);
      String slug = slugOf(url);
      Deque<com.leetmd.core.error.LeetMdException> q = openFailures.get(slug);
      if (q != null && !q.isEmpty()) {
        com.leetmd.core.error.LeetMdException e = q.poll();
        if (e instanceof PageInteractionException x) {
          throw x;
        }
        if (e instanceof com.leetmd.core.error.ProblemNotFoundException x) {
          throw x;
        }
        if (e instanceof com.leetmd.core.error.ChallengeDetectedException x) {
          throw x;
        }
        throw new PageInteractionException(String.valueOf(e.getMessage()), e);
      }
    }

    @Override
    public void selectLanguage(String languageLabel) {
      calls.add("lang:" + languageLabel);
    }

    @Override
    public void insertCode(String code) {
      calls.add("insert");
    }

    @Override
    public String runCode(Duration timeout) {
      calls.add("run");
      String slug = lastSlugFromCalls();
      return runOutputs.getOrDefault(slug, "Run Code Result: Accepted");
    }

    @Override
    public void submit() throws SubmitUncertainException {
      String slug = lastSlugFromCalls();
      submittedSlugs.add(slug);
      calls.add("submit");
      SubmitUncertainException fail = submitFailures.get(slug);
      if (fail != null) {
        throw fail; // click dispatched but outcome unknown
      }
    }

    @Override
    public String awaitVerdictText(Duration pollInterval, Duration timeout) {
      calls.add("awaitVerdict");
      String slug = lastSlugFromCalls();
      Deque<String> q = verdictQueue.get(slug);
      if (q != null && !q.isEmpty()) {
        return q.poll();
      }
      return verdictTexts.getOrDefault(slug, "Accepted");
    }

    @Override
    public void close() {}

    private String slugOf(String url) {
      String trimmed = url.replaceAll("/$", "");
      return trimmed.substring(trimmed.lastIndexOf('/') + 1);
    }

    private String lastSlugFromCalls() {
      for (int i = calls.size() - 1; i >= 0; i--) {
        String c = calls.get(i);
        if (c.startsWith("open:")) {
          return slugOf(c.substring("open:".length()));
        }
      }
      return "";
    }
  }

  static final class RecordingGate implements ConfirmationGate {
    int batchCalls;
    int problemCalls;
    boolean denyBatch;
    boolean denyAtSecondProblem;

    @Override
    public void confirmBatch(Manifest manifest) throws GateDeniedException {
      batchCalls++;
      if (denyBatch) {
        throw new GateDeniedException("user said no");
      }
    }

    @Override
    public void confirmProblem(ProblemEntry entry) throws GateDeniedException {
      problemCalls++;
      if (denyAtSecondProblem && problemCalls >= 2) {
        throw new GateDeniedException("declined " + entry.slug());
      }
    }
  }

  // ---------- helpers ----------

  private static ProblemEntry ok(int idx, String slug, String sha) {
    return new ProblemEntry(
        idx,
        "Title " + slug,
        slug,
        SlugResolver.Source.URL,
        "https://leetcode.com/problems/" + slug + "/",
        "java",
        "Java",
        "class Solution {}",
        sha,
        "Easy",
        "array",
        null,
        Map.of(),
        ProblemEntry.EntryStatus.OK);
  }

  private static ProblemEntry status(int idx, String slug, ProblemEntry.EntryStatus st) {
    ProblemEntry base = ok(idx, slug, "sha-" + slug);
    return new ProblemEntry(
        base.index(),
        base.title(),
        base.slug(),
        base.slugSource(),
        base.url(),
        base.language(),
        base.leetCodeLabel(),
        base.code(),
        base.codeSha256(),
        base.difficulty(),
        base.tags(),
        base.notes(),
        base.extraMetadata(),
        st);
  }

  private static Manifest manifestOf(ProblemEntry... entries) {
    return new Manifest("problems.md", Instant.now(), List.of(entries), List.of());
  }

  private RunOrchestrator orchestrator(FakeDriver driver, RunConfig cfg, ConfirmationGate gate) {
    return new RunOrchestrator(
        manifestOf(entries),
        cfg,
        journal,
        driver,
        gate,
        control,
        events::add,
        "r-test",
        "problems.md",
        new RateLimiter(cfg, fakeClock::get, new Random(1)),
        ms -> fakeClock.addAndGet(Math.max(0, ms)));
  }

  private ProblemEntry[] entries = new ProblemEntry[0];

  private void setEntries(ProblemEntry... e) {
    this.entries = e;
  }

  private Set<RunState> statesOf(String slug) {
    Set<RunState> out = EnumSet.noneOf(RunState.class);
    for (RunEvent e : events) {
      if (slug.equals(e.slug()) && e.state() != null) {
        out.add(e.state());
      }
    }
    return out;
  }

  private List<String> edgesOf(String slug) {
    List<String> edges = new ArrayList<>();
    RunState prev = null;
    for (RunEvent e : events) {
      if (!slug.equals(e.slug()) || e.state() == null) {
        continue;
      }
      if (prev != null && prev != e.state()) {
        edges.add(prev + "->" + e.state());
      }
      prev = e.state();
    }
    return edges;
  }

  // ---------- tests ----------

  @Test
  void happyPathCoversFullLifecycleAndJournalsIntentBeforeResult() throws Exception {
    setEntries(ok(0, "two-sum", "sha-a"), ok(1, "valid-parentheses", "sha-b"));
    FakeDriver driver = new FakeDriver();
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(2, summary.submitted());
    assertEquals(2, summary.accepted());
    assertEquals(0, summary.interrupted());
    assertEquals(List.of("two-sum", "valid-parentheses"), driver.submittedSlugs);

    // full state set for problem 1 (runBeforeSubmit=false path)
    Set<RunState> want =
        EnumSet.of(
            RunState.PLANNED,
            RunState.NAVIGATING,
            RunState.LANGUAGE_SELECT,
            RunState.CODE_INSERTED,
            RunState.INTENT_RECORDED,
            RunState.SUBMITTING,
            RunState.AWAITING_RESULT,
            RunState.RESULT);
    assertTrue(
        statesOf("two-sum").containsAll(want),
        "missing states: " + EnumSet.complementOf(EnumSet.copyOf(statesOf("two-sum"))));

    assertTrue(
        edgesOf("two-sum").contains("CODE_INSERTED->INTENT_RECORDED"),
        "runBeforeSubmit=false edge: " + edgesOf("two-sum"));
    // journal pairing: intent BEFORE result, same (runId, slug, attempt)
    var all = journal.readAll();
    assertEquals(4, all.size());
    assertEquals(SubmissionState.INTENT_RECORDED, all.get(0).state());
    assertEquals(SubmissionState.RESULT, all.get(1).state());
    assertEquals("two-sum", all.get(0).slug());
    assertEquals(Verdict.ACCEPTED, all.get(1).verdict());
    assertTrue(journal.scan().danglingIntents().isEmpty());
  }

  @Test
  void runBeforeSubmitRoutesThroughRunningCodeAndSkipsOnCompileError() throws Exception {
    setEntries(ok(0, "bad-compile", "sha-x"), ok(1, "good-one", "sha-y"));
    FakeDriver driver = new FakeDriver();
    driver.runOutputs.put("bad-compile", "Run Code Result: Compile Error");
    RunConfig cfg =
        new RunConfig(
            true,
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
    RunSummary summary = orchestrator(driver, cfg, ConfirmationGate.AUTO_APPROVE).run();

    assertTrue(statesOf("bad-compile").contains(RunState.RUNNING_CODE));
    assertTrue(statesOf("bad-compile").contains(RunState.SKIPPED));
    assertFalse(
        driver.submittedSlugs.contains("bad-compile"), "compile error → submit never called");
    assertTrue(driver.submittedSlugs.contains("good-one"), "run continues to next problem");
    assertEquals(1, summary.submitted());
    assertEquals(1, summary.skipped());
    // no intent ever journaled for the skipped problem
    assertTrue(journal.readAll().stream().noneMatch(r -> r.slug().equals("bad-compile")));
    // edge RUNNING_CODE→INTENT_RECORDED exercised on the good problem
    assertTrue(
        edgesOf("good-one").contains("RUNNING_CODE->INTENT_RECORDED"),
        edgesOf("good-one").toString());
    // edge CODE_INSERTED→RUNNING_CODE on both
    assertTrue(edgesOf("bad-compile").contains("CODE_INSERTED->RUNNING_CODE"));
  }

  @Test
  void uncertainSubmitYieldsInterruptedDanglingIntentNeverResult() throws Exception {
    setEntries(ok(0, "flaky-net", "sha-f"), ok(1, "next-one", "sha-n"));
    FakeDriver driver = new FakeDriver();
    driver.submitFailures.put(
        "flaky-net", new SubmitUncertainException("network lost right after click"));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(1, summary.interrupted());
    assertTrue(statesOf("flaky-net").contains(RunState.INTERRUPTED));
    assertTrue(
        edgesOf("flaky-net").contains("SUBMITTING->INTERRUPTED"), edgesOf("flaky-net").toString());
    // journal: intent present, NO result → dangling (never auto-resubmit on recovery)
    var rec = journal.scan();
    assertEquals(1, rec.danglingIntents().size());
    assertEquals("flaky-net", rec.danglingIntents().get(0).slug());
    // run itself continued to the next problem
    assertTrue(driver.submittedSlugs.contains("next-one"));
  }

  @Test
  void verdictPollingTimeoutMapsToSubmissionFailed() throws Exception {
    setEntries(ok(0, "slow-judge", "sha-s"));
    FakeDriver driver = new FakeDriver();
    driver.verdictTexts.put("slow-judge", ""); // blank → timeout path
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(1, summary.items().size());
    assertEquals(Verdict.SUBMISSION_FAILED, summary.items().get(0).verdict());
    assertEquals(RunState.RESULT, summary.items().get(0).state());
    var results =
        journal.readAll().stream().filter(r -> r.state() == SubmissionState.RESULT).toList();
    assertEquals(1, results.size());
    assertEquals(Verdict.SUBMISSION_FAILED, results.get(0).verdict());
  }

  @Test
  void preSubmitTransientErrorRetriesThenSucceeds() throws Exception {
    setEntries(ok(0, "retry-me", "sha-r"));
    FakeDriver driver = new FakeDriver();
    driver.openFailures.put(
        "retry-me",
        new ArrayDeque<>(
            List.of(new PageInteractionException("Navigation to x failed: connection reset"))));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(1, summary.submitted());
    List<String> edges = edgesOf("retry-me");
    assertTrue(edges.contains("FAILED_PRE_SUBMIT->NAVIGATING"), edges.toString());
    assertTrue(edges.contains("NAVIGATING->FAILED_PRE_SUBMIT"), edges.toString());
  }

  @Test
  void preSubmitValidationErrorFailsWithoutRetry() throws Exception {
    setEntries(ok(0, "editor-broken", "sha-e"));
    FakeDriver driver = new FakeDriver();
    driver.openFailures.put(
        "editor-broken",
        new ArrayDeque<>(
            List.of(
                new PageInteractionException("Language \"Rust\" not found in the open dropdown"))));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(0, summary.submitted());
    assertEquals(1, summary.items().size());
    assertEquals(RunState.FAILED_PRE_SUBMIT, summary.items().get(0).state());
    // exactly one open attempt (no retry for validation)
    long opens = driver.calls.stream().filter(c -> c.startsWith("open:")).count();
    assertEquals(1, opens, "validation errors are never retried");
  }

  @Test
  void transientRetriesExhaustEndsInFailedPreSubmit() throws Exception {
    setEntries(ok(0, "dead-page", "sha-d"));
    FakeDriver driver = new FakeDriver();
    driver.openFailures.put(
        "dead-page",
        new ArrayDeque<>(
            List.of(
                new PageInteractionException("Navigation timed out"),
                new PageInteractionException("Navigation timed out"),
                new PageInteractionException("Navigation timed out"),
                new PageInteractionException("Navigation timed out"))));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(0, summary.submitted());
    assertEquals(RunState.FAILED_PRE_SUBMIT, summary.items().get(0).state());
    long opens = driver.calls.stream().filter(c -> c.startsWith("open:")).count();
    assertEquals(3, opens, "1 initial + 2 retries (defaults)");
    assertNull(
        journal.readAll().stream().findFirst().orElse(null), "no journal record without an intent");
  }

  @Test
  void batchGateDeniedMeansZeroSubmissions() throws Exception {
    setEntries(ok(0, "a", "sha1"), ok(1, "b", "sha2"));
    FakeDriver driver = new FakeDriver();
    RecordingGate gate = new RecordingGate();
    gate.denyBatch = true;
    RunSummary summary = orchestrator(driver, RunConfig.defaults(), gate).run();

    assertEquals(RunSummary.RunOutcome.ABORTED_GATE_DENIED, summary.outcome());
    assertEquals(1, gate.batchCalls);
    assertTrue(driver.calls.isEmpty(), "no browser work after gate denial");
    assertEquals(0, driver.submittedSlugs.size());
    assertTrue(journal.readAll().isEmpty(), "nothing journaled");
  }

  @Test
  void batchGateSatisfiedSubmitsExactlyOncePerProblem() throws Exception {
    setEntries(ok(0, "a", "sha1"), ok(1, "b", "sha2"));
    FakeDriver driver = new FakeDriver();
    RecordingGate gate = new RecordingGate();
    RunSummary summary = orchestrator(driver, RunConfig.defaults(), gate).run();

    assertEquals(1, gate.batchCalls);
    assertEquals(0, gate.problemCalls, "BATCH mode does not prompt per problem");
    assertEquals(2, driver.submittedSlugs.size());
    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
  }

  @Test
  void perProblemGateDenialStopsBeforeSecondSubmission() throws Exception {
    setEntries(ok(0, "first", "sha1"), ok(1, "second", "sha2"));
    FakeDriver driver = new FakeDriver();
    RecordingGate gate = new RecordingGate();
    gate.denyAtSecondProblem = true;
    RunConfig cfg =
        new RunConfig(
            false,
            RunConfig.ConfirmationMode.PER_PROBLEM,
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
    RunSummary summary = orchestrator(driver, cfg, gate).run();

    assertEquals(RunSummary.RunOutcome.ABORTED_GATE_DENIED, summary.outcome());
    assertEquals(List.of("first"), driver.submittedSlugs, "second never submitted");
    assertTrue(
        driver.calls.stream().noneMatch(c -> c.contains("second")),
        "second problem never even opened");
  }

  @Test
  void consecutiveFailuresAutoPause() throws Exception {
    setEntries(ok(0, "f1", "s1"), ok(1, "f2", "s2"), ok(2, "f3", "s3"));
    FakeDriver driver = new FakeDriver();
    driver.verdictTexts.put("f1", "Wrong Answer");
    driver.verdictTexts.put("f2", "Wrong Answer");
    RunConfig cfg =
        new RunConfig(
            false,
            RunConfig.ConfirmationMode.NONE,
            0,
            0,
            50,
            2,
            3,
            List.of(5, 15),
            120,
            1500L,
            600,
            30);
    RunSummary summary = orchestrator(driver, cfg, ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.PAUSED_BY_FAILURE_LIMIT, summary.outcome());
    assertEquals(2, summary.submitted(), "third problem never attempted");
    assertTrue(
        events.stream()
            .anyMatch(
                e ->
                    e.type() == RunEvent.Type.RUN_PAUSED
                        && e.message().contains("consecutive failures")));
    assertFalse(driver.submittedSlugs.contains("f3"));
  }

  @Test
  void perRunCapStopsTheRun() throws Exception {
    setEntries(ok(0, "c1", "s1"), ok(1, "c2", "s2"));
    FakeDriver driver = new FakeDriver();
    RunConfig cfg =
        new RunConfig(
            false,
            RunConfig.ConfirmationMode.NONE,
            0,
            0,
            1,
            3,
            3,
            List.of(5, 15),
            120,
            1500L,
            600,
            30);
    RunSummary summary = orchestrator(driver, cfg, ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.LIMIT_REACHED, summary.outcome());
    assertEquals(1, summary.submitted());
    assertFalse(driver.submittedSlugs.contains("c2"));
  }

  @Test
  void cancelBeforeStartMeansZeroWork() throws Exception {
    setEntries(ok(0, "x", "s1"));
    FakeDriver driver = new FakeDriver();
    control.cancel();
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.CANCELLED, summary.outcome());
    assertTrue(driver.calls.isEmpty());
    assertTrue(journal.readAll().isEmpty());
  }

  @Test
  void cancelAtProblemBoundaryLeavesCurrentProblemAlone() throws Exception {
    setEntries(ok(0, "p1", "s1"), ok(1, "p2", "s2"));
    FakeDriver driver = new FakeDriver();
    RunListener cancelOnFirstFinish =
        e -> {
          events.add(e);
          if (e.type() == RunEvent.Type.PROBLEM_FINISHED && "p1".equals(e.slug())) {
            control.cancel();
          }
        };
    RunOrchestrator orch =
        new RunOrchestrator(
            manifestOf(entries),
            RunConfig.defaults(),
            journal,
            driver,
            ConfirmationGate.AUTO_APPROVE,
            control,
            cancelOnFirstFinish,
            "r-cancel",
            "problems.md",
            new RateLimiter(RunConfig.defaults(), fakeClock::get, new Random(1)),
            ms -> fakeClock.addAndGet(Math.max(0, ms)));
    RunSummary summary = orch.run();

    assertEquals(RunSummary.RunOutcome.CANCELLED, summary.outcome());
    assertEquals(List.of("p1"), driver.submittedSlugs, "p1 completed before the boundary");
    assertFalse(driver.calls.stream().anyMatch(c -> c.contains("p2")), "p2 never started");
  }

  @Test
  void authTimeoutAbortsWithoutBrowserWork() throws Exception {
    setEntries(ok(0, "need-login", "s1"));
    FakeDriver driver = new FakeDriver();
    driver.auth = AuthState.ANONYMOUS;
    driver.loginResult = AuthState.ANONYMOUS;
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT, summary.outcome());
    assertEquals(1, driver.detectAuthCalls);
    assertTrue(driver.calls.contains("waitForLogin"));
    assertTrue(
        driver.calls.stream().noneMatch(c -> c.startsWith("open:")),
        "never opened a problem without a session");
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.AUTH_NEEDED));
  }

  @Test
  void autoNavigatesToLeetCodeBeforeAuthAndProblemWork() throws Exception {
    // Regression: browser must navigate automatically, before the auth check, not stay on
    // about:blank.
    setEntries(ok(0, "nav-problem", "s1"));
    FakeDriver driver = new FakeDriver();
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(1, summary.submitted());
    int landingIdx = driver.calls.indexOf("openAuthLanding:https://leetcode.com/");
    assertTrue(landingIdx >= 0, "must auto-navigate to LeetCode landing: " + driver.calls);
    int problemIdx =
        driver.calls.stream()
            .mapToInt(c -> c.startsWith("open:") ? driver.calls.indexOf(c) : -1)
            .filter(i -> i >= 0)
            .findFirst()
            .orElse(-1);
    assertTrue(problemIdx > landingIdx, "landing navigation must precede problem navigation");
  }

  @Test
  void initialChallengePausesUntilClearedThenResumes() throws Exception {
    setEntries(ok(0, "cf-problem", "s1"));
    FakeDriver driver = new FakeDriver();
    driver.authSequence.add(AuthState.CHALLENGE_SUSPECTED); // on open (Cloudflare)
    driver.authSequence.add(AuthState.AUTHENTICATED); // after human clears it
    driver.challengeCleared = true;
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertTrue(driver.calls.contains("awaitChallengeCleared"), "waited for human to clear CF");
    assertEquals(1, summary.submitted(), "resumed after challenge cleared");
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.CHALLENGE_DETECTED));
  }

  @Test
  void initialChallengeNotClearedAbortsWithoutSubmitting() throws Exception {
    setEntries(ok(0, "cf-stuck", "s1"));
    FakeDriver driver = new FakeDriver();
    driver.authSequence.add(AuthState.CHALLENGE_SUSPECTED);
    driver.challengeCleared = false;
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT, summary.outcome());
    assertTrue(driver.submittedSlugs.isEmpty(), "never submits behind a Cloudflare block");
    assertTrue(
        driver.calls.stream().noneMatch(c -> c.startsWith("open:")),
        "never opens a problem behind a Cloudflare block");
  }

  @Test
  void challengeDuringOpenPausesUntilClearedThenResumes() throws Exception {
    setEntries(ok(0, "challenged", "s1"));
    FakeDriver driver = new FakeDriver();
    driver.openFailures.put(
        "challenged",
        new ArrayDeque<>(
            List.of(new com.leetmd.core.error.ChallengeDetectedException("CAPTCHA on page"))));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertTrue(driver.calls.contains("awaitChallengeCleared"), "waited for the human");
    assertEquals(1, summary.submitted(), "resumed after clearing");
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.CHALLENGE_DETECTED));
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.CHALLENGE_CLEARED));
  }

  @Test
  void crossRunDedupeSkipsAlreadyAccepted() throws Exception {
    // seed the journal with an accepted result for the same slug+sha
    journal.append(
        SubmissionJournal.JournalRecord.result(
            "r-old",
            "problems.md",
            "dup-problem",
            "java",
            "sha-dup",
            1,
            Verdict.ACCEPTED,
            100,
            null));
    setEntries(ok(0, "dup-problem", "sha-dup"));
    FakeDriver driver = new FakeDriver();
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(0, summary.submitted());
    assertEquals(1, summary.skipped());
    assertEquals(RunState.SKIPPED, summary.items().get(0).state());
    assertTrue(summary.items().get(0).note().contains("SKIPPED_ALREADY_ACCEPTED"));
    assertTrue(driver.calls.isEmpty(), "skipped before any browser work");
  }

  @Test
  void nonOkEntriesAreSkippedWithStatusNote() throws Exception {
    setEntries(status(0, "dup-entry", ProblemEntry.EntryStatus.SKIPPED_DUPLICATE));
    FakeDriver driver = new FakeDriver();
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunState.SKIPPED, summary.items().get(0).state());
    assertTrue(summary.items().get(0).note().contains("SKIPPED_DUPLICATE"));
    assertTrue(driver.calls.isEmpty());
  }

  @Test
  void transitionCoverageMatchesSpecDiagramEdges() throws Exception {
    // scenario 1: happy + dup-skip + compile-skip + uncertain + timeout + validation-fail
    setEntries(
        ok(0, "happy", "h1"),
        status(1, "dup", ProblemEntry.EntryStatus.SKIPPED_DUPLICATE),
        ok(2, "compile-bad", "c1"),
        ok(3, "uncertain", "u1"),
        ok(4, "timeout-verdict", "t1"),
        ok(5, "editor-fail", "e1"),
        ok(6, "transient-then-ok", "n1"));
    FakeDriver driver = new FakeDriver();
    driver.runOutputs.put("compile-bad", "Compilation Error");
    driver.submitFailures.put("uncertain", new SubmitUncertainException("net lost"));
    driver.verdictTexts.put("timeout-verdict", "");
    driver.openFailures.put(
        "editor-fail",
        new ArrayDeque<>(
            List.of(new PageInteractionException("selector 'editor' not found — layout changed"))));
    driver.openFailures.put(
        "transient-then-ok",
        new ArrayDeque<>(List.of(new PageInteractionException("Navigation failed: timeout"))));
    RunConfig cfg =
        new RunConfig(
            true,
            RunConfig.ConfirmationMode.NONE,
            0,
            0,
            50,
            10,
            3,
            List.of(5, 15),
            120,
            1500L,
            600,
            30);
    RunSummary summary = orchestrator(driver, cfg, ConfirmationGate.AUTO_APPROVE).run();

    Set<String> allEdges = new HashSet<>();
    for (ProblemEntry e : entries) {
      allEdges.addAll(edgesOf(e.slug()));
    }
    Set<String> specEdges =
        Set.of(
            "PLANNED->SKIPPED",
            "PLANNED->NAVIGATING",
            "NAVIGATING->LANGUAGE_SELECT",
            "LANGUAGE_SELECT->CODE_INSERTED",
            "CODE_INSERTED->RUNNING_CODE",
            "RUNNING_CODE->INTENT_RECORDED",
            "INTENT_RECORDED->SUBMITTING",
            "SUBMITTING->AWAITING_RESULT",
            "SUBMITTING->INTERRUPTED",
            "AWAITING_RESULT->RESULT",
            "NAVIGATING->FAILED_PRE_SUBMIT",
            "FAILED_PRE_SUBMIT->NAVIGATING");
    Set<String> missing =
        EnumSet.noneOf(RunState.class).isEmpty() ? new HashSet<>() : new HashSet<>();
    missing.addAll(specEdges);
    missing.removeAll(allEdges);
    assertTrue(
        missing.isEmpty(),
        "spec edges never exercised: " + missing + "\nall observed: " + allEdges);

    // terminal states observed
    Set<RunState> allStates = EnumSet.noneOf(RunState.class);
    for (ProblemEntry e : entries) {
      allStates.addAll(statesOf(e.slug()));
    }
    assertTrue(allStates.contains(RunState.INTERRUPTED));
    assertTrue(allStates.contains(RunState.FAILED_PRE_SUBMIT));
    assertTrue(allStates.contains(RunState.SKIPPED));
    assertTrue(allStates.contains(RunState.RESULT));
    // FAILED_PRE_SUBMIT terminal edge (retries exhausted) — editor-fail never retried →
    // its FAILED_PRE_SUBMIT is terminal; covered implicitly by "no NAVIGATING after"
    List<String> editorEdges = edgesOf("editor-fail");
    assertTrue(editorEdges.contains("NAVIGATING->FAILED_PRE_SUBMIT"));
    assertFalse(
        editorEdges.contains("FAILED_PRE_SUBMIT->NAVIGATING"), "validation failure must not retry");
    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
  }

  @Test
  void rateLimiterSleepsBetweenSubmissions() throws Exception {
    setEntries(ok(0, "r1", "s1"), ok(1, "r2", "s2"));
    FakeDriver driver = new FakeDriver();
    List<Long> sleeps = new ArrayList<>();
    RunConfig cfg =
        new RunConfig(
            false,
            RunConfig.ConfirmationMode.NONE,
            20,
            20,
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
            manifestOf(entries),
            cfg,
            journal,
            driver,
            ConfirmationGate.AUTO_APPROVE,
            control,
            events::add,
            "r-rate",
            "problems.md",
            new RateLimiter(cfg, fakeClock::get, new Random(5)),
            ms -> {
              sleeps.add(ms);
              fakeClock.addAndGet(Math.max(0, ms));
            });
    RunSummary summary = orch.run();

    assertEquals(2, summary.submitted());
    // first problem: no wait (no prior submit); second: waited the jittered 20s delay
    assertTrue(sleeps.get(0) == 0, "first submission never waits: " + sleeps.get(0));
    assertTrue(
        sleeps.get(1) >= 16_000 && sleeps.get(1) <= 24_000,
        "second waits ±20% of 20s: " + sleeps.get(1));
  }

  // ---------- P5-3: session expiry mid-run ----------

  @Test
  void expiryDuringNavigationWaitsForReloginThenResumes() throws Exception {
    setEntries(ok(0, "expiring", "x1"));
    FakeDriver driver = new FakeDriver();
    driver.auth = AuthState.ANONYMOUS; // cookie gone by the time the run starts
    driver.loginResult = AuthState.AUTHENTICATED;
    driver.openFailures.put(
        "expiring",
        new ArrayDeque<>(
            List.of(new PageInteractionException("page redirected — please sign in to continue"))));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(1, summary.submitted(), "resumed after re-login");
    assertTrue(driver.calls.contains("waitForLogin"));
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.AUTH_NEEDED));
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.AUTH_OK));
  }

  @Test
  void expiryAtVerdictReloginsAndResumesSameProblem() throws Exception {
    setEntries(ok(0, "mid-run-expiry", "m1"));
    FakeDriver driver = new FakeDriver();
    driver.loginResult = AuthState.AUTHENTICATED;
    driver.verdictQueue.put(
        "mid-run-expiry", new ArrayDeque<>(List.of("Please sign in to continue", "Accepted")));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.COMPLETED, summary.outcome());
    assertEquals(1, summary.accepted(), "second attempt accepted");
    // both attempts journaled: AUTH verdict then ACCEPTED (paired intents)
    var results =
        journal.readAll().stream().filter(r -> r.state() == SubmissionState.RESULT).toList();
    assertEquals(2, results.size());
    assertEquals(Verdict.AUTHENTICATION_REQUIRED, results.get(0).verdict());
    assertEquals(Verdict.ACCEPTED, results.get(1).verdict());
    assertEquals(2, results.get(1).attempt(), "retry used a new attempt number");
    long intents =
        journal.readAll().stream()
            .filter(r -> r.state() == SubmissionState.INTENT_RECORDED)
            .count();
    assertEquals(2, intents, "every RESULT has its own intent");
    assertTrue(journal.scan().danglingIntents().isEmpty());
    assertTrue(events.stream().anyMatch(e -> e.type() == RunEvent.Type.AUTH_NEEDED));
  }

  @Test
  void verdictAuthExpiryWithFailedReloginAbortsRun() throws Exception {
    setEntries(ok(0, "stuck-auth", "s9"), ok(1, "never", "s8"));
    FakeDriver driver = new FakeDriver();
    driver.loginResult = AuthState.ANONYMOUS;
    driver.verdictQueue.put("stuck-auth", new ArrayDeque<>(List.of("Please sign in to continue")));
    RunSummary summary =
        orchestrator(driver, RunConfig.defaults(), ConfirmationGate.AUTO_APPROVE).run();

    assertEquals(RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT, summary.outcome());
    assertFalse(driver.submittedSlugs.contains("never"), "second problem never attempted");
    assertTrue(
        journal.readAll().stream().anyMatch(r -> r.verdict() == Verdict.AUTHENTICATION_REQUIRED),
        "the AUTH verdict itself is journaled");
  }
}
