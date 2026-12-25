package com.leetmd.run;

import com.leetmd.automation.session.AuthState;
import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.leetmd.core.error.SubmitUncertainException;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import com.leetmd.persist.SubmissionJournal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Per-problem lifecycle executor (ARCHITECTURE §8 state machine + §8.1 journal invariant).
 *
 * <p>Safety properties enforced here:
 *
 * <ul>
 *   <li><b>Atomic intent→click window:</b> between the fsynced INTENT_RECORDED append and the
 *       submit click there is NO pause check, cancel check, or other code (§8.1).
 *   <li><b>Uncertain outcomes</b> (network loss after the click) → INTERRUPTED, dangling intent,
 *       never a blind retry (FR-15).
 *   <li><b>Gates:</b> a denied confirmation aborts with zero submissions (ADR-012).
 *   <li><b>Rate limits</b> (delay/cap/failure-stall) are checked before the intent, never inside
 *       the atomic window.
 * </ul>
 */
public final class RunOrchestrator {

  /** Where the run opens the browser to (LeetCode). Automatic-navigation target for login. */
  private static final String AUTH_LANDING_URL = "https://leetcode.com/";

  private final Manifest manifest;
  private final RunConfig config;
  private final SubmissionJournal journal;
  private final SubmissionDriver driver;
  private final ConfirmationGate gate;
  private final RunControl control;
  private final RunListener listener;
  private final RateLimiter rateLimiter;
  private final RetryPolicy retryPolicy;
  private final String runId;
  private final String sourceFile;
  private final SleepSource sleep;

  private final List<RunSummary.Item> items = new ArrayList<>();
  private final Map<String, Integer> attempts = new HashMap<>();
  private final Set<String> acceptedThisRun = new HashSet<>();
  private final Set<String> reAuthTried = new HashSet<>();
  private int accepted;
  private int skipped;
  private int interrupted;
  private boolean pausedByFailureLimit;
  private boolean stopForLimit;
  private boolean stopForAuthTimeout;

  /** Sleep seam so tests do not really wait on backoff/rate delays. */
  interface SleepSource {
    void sleep(long millis) throws InterruptedException;
  }

  private static final SleepSource REAL_SLEEP =
      ms -> {
        if (ms > 0) {
          Thread.sleep(ms);
        }
      };

  public RunOrchestrator(
      Manifest manifest,
      RunConfig config,
      SubmissionJournal journal,
      SubmissionDriver driver,
      ConfirmationGate gate,
      RunControl control,
      RunListener listener,
      String runId,
      String sourceFile) {
    this(
        manifest,
        config,
        journal,
        driver,
        gate,
        control,
        listener,
        runId,
        sourceFile,
        new RateLimiter(config),
        REAL_SLEEP);
  }

  /** Full constructor with injected limiter/sleep (deterministic tests). */
  public RunOrchestrator(
      Manifest manifest,
      RunConfig config,
      SubmissionJournal journal,
      SubmissionDriver driver,
      ConfirmationGate gate,
      RunControl control,
      RunListener listener,
      String runId,
      String sourceFile,
      RateLimiter rateLimiter,
      SleepSource sleep) {
    this.manifest = manifest;
    this.config = config;
    this.journal = journal;
    this.driver = driver;
    this.gate = gate;
    this.control = control;
    this.listener = listener == null ? e -> {} : listener;
    this.runId = runId;
    this.sourceFile = sourceFile;
    this.rateLimiter = rateLimiter;
    this.retryPolicy = new RetryPolicy(config);
    this.sleep = sleep;
  }

  /** Executes the run; never throws for per-problem failures — they become items. */
  public RunSummary run() {
    emit(RunEvent.of(RunEvent.Type.RUN_STARTED, "Run " + runId + " started"));
    RunSummary.RunOutcome outcome = RunSummary.RunOutcome.COMPLETED;

    try {
      if (config.confirmationMode() == RunConfig.ConfirmationMode.BATCH) {
        gate.confirmBatch(manifest);
      }
    } catch (ConfirmationGate.GateDeniedException e) {
      emit(RunEvent.of(RunEvent.Type.RUN_CANCELLED, "Confirmation denied: " + e.getMessage()));
      return finish(
          RunSummary.RunOutcome.ABORTED_GATE_DENIED, "User declined the batch confirmation");
    }

    // Cancelled before start => zero browser work (invariant covered by regression tests).
    if (control.isCancelled()) {
      emit(RunEvent.of(RunEvent.Type.RUN_CANCELLED, "Cancelled before start"));
      return finish(RunSummary.RunOutcome.CANCELLED, "Cancelled before start");
    }

    // Only open/navigate/auth-gate when at least one entry will actually need the browser.
    // All-skipped runs (invalid entries / already accepted in journal) must do no browser work.
    boolean needsBrowserWork = hasBrowserWork();
    if (needsBrowserWork) {
      // Bring the browser to LeetCode BEFORE any auth check so the user lands on the real site
      // (automatic navigation), cookie checks run against a valid origin, and any challenge is
      // surfaced immediately. The per-problem loop still navigates to each problem afterwards.
      try {
        driver.openAuthLanding(AUTH_LANDING_URL);
      } catch (PageInteractionException e) {
        emit(RunEvent.of(RunEvent.Type.WARNING, "Could not open LeetCode: " + e.getMessage()));
      }

      // login gate before any browser work (FR-06)
      AuthState auth = driver.detectAuth();
      if (auth == AuthState.CHALLENGE_SUSPECTED) {
        emit(
            RunEvent.of(
                RunEvent.Type.CHALLENGE_DETECTED,
                "Security/Cloudflare challenge on open — solve it in the browser window"));
        if (!driver.awaitChallengeCleared(config.authWaitTimeout())) {
          return finish(
              RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT,
              "Security challenge not cleared within "
                  + config.authWaitTimeout().toSeconds()
                  + "s");
        }
        auth = driver.detectAuth();
      }
      if (auth != AuthState.AUTHENTICATED) {
        emit(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "Sign in to LeetCode in the browser window"));
        auth = driver.waitForLogin(config.authWaitTimeout());
        if (auth == AuthState.CHALLENGE_SUSPECTED) {
          emit(RunEvent.of(RunEvent.Type.CHALLENGE_DETECTED, "Challenge during login wait"));
          return finish(
              RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT,
              "Security challenge during login — automation stopped (ADR-018)");
        }
        if (auth != AuthState.AUTHENTICATED) {
          return finish(
              RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT,
              "Login not completed within " + config.authWaitTimeout().toSeconds() + "s");
        }
        emit(RunEvent.of(RunEvent.Type.AUTH_OK, "Signed in"));
      }
    } // needsBrowserWork

    for (ProblemEntry entry : manifest.entries()) {
      if (control.isCancelled()) {
        outcome = RunSummary.RunOutcome.CANCELLED;
        emit(RunEvent.of(RunEvent.Type.RUN_CANCELLED, "Cancelled before " + entry.slug()));
        break;
      }
      if (control.isPaused()) {
        emit(RunEvent.of(RunEvent.Type.RUN_PAUSED, "Paused before " + entry.slug()));
        control.awaitIfPaused();
        if (control.isCancelled()) {
          outcome = RunSummary.RunOutcome.CANCELLED;
          emit(RunEvent.of(RunEvent.Type.RUN_CANCELLED, "Cancelled while paused"));
          break;
        }
        emit(RunEvent.of(RunEvent.Type.RUN_RESUMED, "Resumed at " + entry.slug()));
      }

      processProblem(entry);
      if (stopForGate) {
        outcome = RunSummary.RunOutcome.ABORTED_GATE_DENIED;
        break;
      }
      if (stopForAuthTimeout) {
        outcome = RunSummary.RunOutcome.ABORTED_AUTH_TIMEOUT;
        break;
      }
      if (pausedByFailureLimit) {
        outcome = RunSummary.RunOutcome.PAUSED_BY_FAILURE_LIMIT;
        break;
      }
      if (stopForLimit) {
        outcome = RunSummary.RunOutcome.LIMIT_REACHED;
        break;
      }
    }

    return finish(outcome, null);
  }

  /**
   * True if at least one entry will need the browser (status OK and not already accepted). Mirrors
   * the pre-navigation skip checks in {@link #processProblem} so that all-skipped runs do zero
   * browser work — no launch-navigation, no auth prompt.
   */
  private boolean hasBrowserWork() {
    for (ProblemEntry entry : manifest.entries()) {
      if (entry.status() != ProblemEntry.EntryStatus.OK) {
        continue;
      }
      String key = entry.slug() + "|" + entry.codeSha256();
      if (acceptedThisRun.contains(key)) {
        continue;
      }
      if (config.dedupeWindowDays() > 0 && entry.codeSha256() != null) {
        try {
          Instant since = Instant.now().minusSeconds(config.dedupeWindowDays() * 86400L);
          boolean prior =
              journal.acceptedWithin(entry.slug(), since).stream()
                  .anyMatch(r -> entry.codeSha256().equals(r.codeSha256()));
          if (prior) {
            continue;
          }
        } catch (Exception e) {
          // Dedupe check failure is treated as "needs browser" — processProblem will warn again.
          return true;
        }
      }
      return true;
    }
    return false;
  }

  private void processProblem(ProblemEntry entry) {
    String slug = entry.slug();
    state(slug, RunState.PLANNED);

    // policy skips (duplicates from validation, invalid entries)
    if (entry.status() != ProblemEntry.EntryStatus.OK) {
      item(slug, RunState.SKIPPED, null, "entry status " + entry.status());
      emit(RunEvent.finished(slug, RunState.SKIPPED, null, "Skipped: " + entry.status()));
      skipped++;
      return;
    }

    // dedupe §8.2: in-run accepted, then cross-run accepted within window
    String key = slug + "|" + entry.codeSha256();
    if (acceptedThisRun.contains(key)) {
      skipAccepted(entry, "SKIPPED_ALREADY_ACCEPTED (this run)");
      return;
    }
    if (config.dedupeWindowDays() > 0 && entry.codeSha256() != null) {
      try {
        Instant since = Instant.now().minusSeconds(config.dedupeWindowDays() * 86400L);
        boolean prior =
            journal.acceptedWithin(slug, since).stream()
                .anyMatch(r -> entry.codeSha256().equals(r.codeSha256()));
        if (prior) {
          skipAccepted(
              entry,
              "SKIPPED_ALREADY_ACCEPTED (journal, last " + config.dedupeWindowDays() + " days)");
          return;
        }
      } catch (Exception e) {
        emit(
            RunEvent.of(
                RunEvent.Type.WARNING, "Dedupe check failed for " + slug + ": " + e.getMessage()));
      }
    }

    if (config.confirmationMode() == RunConfig.ConfirmationMode.PER_PROBLEM) {
      try {
        gate.confirmProblem(entry);
      } catch (ConfirmationGate.GateDeniedException e) {
        stopForGate = true;
        emit(
            RunEvent.of(
                RunEvent.Type.RUN_CANCELLED,
                "Confirmation denied at " + slug + ": " + e.getMessage()));
        return;
      }
    }

    int attempt = attempts.merge(key, 1, Integer::sum);

    // ---- NAVIGATING → LANGUAGE_SELECT → CODE_INSERTED (with pre-submit retries) ----
    int navAttempt = 0;
    while (true) {
      try {
        state(slug, RunState.NAVIGATING);
        driver.openProblem(problemUrl(entry));
        state(slug, RunState.LANGUAGE_SELECT);
        driver.selectLanguage(entry.leetCodeLabel());
        state(slug, RunState.CODE_INSERTED);
        driver.insertCode(entry.code());
        break;
      } catch (ChallengeDetectedException e) {
        emit(RunEvent.of(RunEvent.Type.CHALLENGE_DETECTED, e.getMessage()));
        boolean cleared = driver.awaitChallengeCleared(config.authWaitTimeout());
        if (!cleared) {
          item(slug, RunState.FAILED_PRE_SUBMIT, null, "Challenge not cleared in time");
          emit(
              RunEvent.finished(
                  slug, RunState.FAILED_PRE_SUBMIT, null, "Challenge not cleared within timeout"));
          return;
        }
        emit(RunEvent.of(RunEvent.Type.CHALLENGE_CLEARED, "Human cleared the challenge"));
        // challenge is not a failure — retry navigation without consuming an attempt
      } catch (ProblemNotFoundException e) {
        item(slug, RunState.RESULT, Verdict.PROBLEM_NOT_FOUND, e.getMessage());
        emit(
            RunEvent.finished(
                slug,
                RunState.RESULT,
                Verdict.PROBLEM_NOT_FOUND,
                "Problem not found — no submission attempted"));
        return;
      } catch (PageInteractionException e) {
        RetryPolicy.ErrorClass cls = RetryPolicy.classify(e);
        if (cls == RetryPolicy.ErrorClass.AUTH) {
          emit(RunEvent.of(RunEvent.Type.AUTH_NEEDED, e.getMessage()));
          AuthState s = driver.waitForLogin(config.authWaitTimeout());
          if (s != AuthState.AUTHENTICATED) {
            stopForAuthTimeout = true;
            item(slug, RunState.FAILED_PRE_SUBMIT, null, "Authentication wait failed");
            return;
          }
          emit(RunEvent.of(RunEvent.Type.AUTH_OK, "Signed in — resuming"));
          continue; // same navAttempt: auth wait is not a failure
        }
        navAttempt++;
        if (retryPolicy.shouldRetry(cls, navAttempt)) {
          state(slug, RunState.FAILED_PRE_SUBMIT);
          emit(
              RunEvent.of(
                  RunEvent.Type.PROBLEM_STATE,
                  slug + " pre-submit failure (" + cls + "), retry " + navAttempt));
          sleepQuietly(retryPolicy.backoff(navAttempt).toMillis());
          continue;
        }
        state(slug, RunState.FAILED_PRE_SUBMIT);
        emit(RunEvent.finished(slug, RunState.FAILED_PRE_SUBMIT, null, e.getMessage()));
        item(slug, RunState.FAILED_PRE_SUBMIT, null, e.getMessage());
        return;
      }
    }

    // ---- optional pre-submit run (P7-1) ----
    if (config.runBeforeSubmit()) {
      String runOut = null;
      int runAuthRetries = 0;
      while (runOut == null) {
        state(slug, RunState.RUNNING_CODE);
        try {
          runOut = driver.runCode(Duration.ofSeconds(config.verdictTimeoutSeconds()));
        } catch (PageInteractionException e) {
          // P5-3: session can expire at the run step too — wait for re-login once, then resume
          if (RetryPolicy.classify(e) == RetryPolicy.ErrorClass.AUTH) {
            emit(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "Session expired during run step"));
            AuthState s = driver.waitForLogin(config.authWaitTimeout());
            if (s == AuthState.AUTHENTICATED && runAuthRetries < 1) {
              runAuthRetries++;
              emit(RunEvent.of(RunEvent.Type.AUTH_OK, "Re-authenticated — retrying run step"));
              continue;
            }
            stopForAuthTimeout = true;
            item(slug, RunState.FAILED_PRE_SUBMIT, null, "Authentication lost at run step");
            return;
          }
          state(slug, RunState.FAILED_PRE_SUBMIT);
          emit(
              RunEvent.finished(
                  slug, RunState.FAILED_PRE_SUBMIT, null, "Run step failed: " + e.getMessage()));
          item(slug, RunState.FAILED_PRE_SUBMIT, null, "Run step failed: " + e.getMessage());
          return;
        }
      }
      Verdict runVerdict = VerdictReader.read(runOut);
      if (runVerdict == Verdict.COMPILATION_ERROR || runVerdict == Verdict.RUNTIME_ERROR) {
        // policy: skip submit, record note, continue with next problem (P7-1)
        skipped++;
        item(
            slug,
            RunState.SKIPPED,
            runVerdict,
            "run reported " + runVerdict.label() + " — submit skipped by policy");
        emit(
            RunEvent.finished(
                slug,
                RunState.SKIPPED,
                runVerdict,
                "Run reported " + runVerdict.label() + "; submit skipped"));
        return;
      }
      // any other run outcome → proceed to submit
    }

    // ---- rate limit + per-run cap happen BEFORE the intent (never inside the window) ----
    if (!rateLimiter.tryReserveSubmission()) {
      stopForLimit = true;
      emit(
          RunEvent.of(
              RunEvent.Type.WARNING,
              "Submission cap already reached — " + slug + " not submitted"));
      return;
    }
    sleepQuietly(rateLimiter.millisUntilNextAllowed());

    // ================= ATOMIC WINDOW: intent → click (§8.1) =================
    try {
      journal.append(
          SubmissionJournal.JournalRecord.intent(
              runId, sourceFile, slug, entry.language(), entry.codeSha256(), attempt));
    } catch (Exception e) {
      state(slug, RunState.FAILED_PRE_SUBMIT);
      item(slug, RunState.FAILED_PRE_SUBMIT, null, "Journal write failed: " + e.getMessage());
      emit(
          RunEvent.finished(
              slug,
              RunState.FAILED_PRE_SUBMIT,
              null,
              "Journal write failed — submission NOT attempted"));
      return; // fail-closed: no click without a durable intent
    }
    state(slug, RunState.INTENT_RECORDED);
    state(slug, RunState.SUBMITTING);
    rateLimiter.markSubmitted();
    try {
      driver.submit();
    } catch (SubmitUncertainException e) {
      state(slug, RunState.INTERRUPTED);
      interrupted++;
      item(slug, RunState.INTERRUPTED, null, e.getMessage());
      emit(
          RunEvent.finished(
              slug,
              RunState.INTERRUPTED,
              null,
              "Submit outcome uncertain — run interrupted; resolve manually (never auto-retried)"));
      return;
    } catch (PageInteractionException e) {
      // click definitely did NOT happen (e.g. button missing) → resolve intent honestly
      try {
        journal.append(
            SubmissionJournal.JournalRecord.result(
                runId,
                sourceFile,
                slug,
                entry.language(),
                entry.codeSha256(),
                attempt,
                Verdict.SUBMISSION_FAILED,
                0,
                "submit click failed pre-send: " + e.getMessage()));
      } catch (Exception ignored) {
        // intent stays dangling → recovery will flag it; nothing more we can do here
      }
      state(slug, RunState.RESULT);
      item(slug, RunState.RESULT, Verdict.SUBMISSION_FAILED, e.getMessage());
      emit(
          RunEvent.finished(
              slug,
              RunState.RESULT,
              Verdict.SUBMISSION_FAILED,
              "Submit button interaction failed — no click sent"));
      rateLimiter.recordOutcome(Verdict.SUBMISSION_FAILED);
      checkStopConditions(slug);
      return;
    }
    // ================= END ATOMIC WINDOW =================

    state(slug, RunState.AWAITING_RESULT);
    String verdictText;
    try {
      verdictText = driver.awaitVerdictText(config.verdictPollInterval(), config.verdictTimeout());
    } catch (PageInteractionException e) {
      // click happened but the verdict could not be read → outcome unknown → INTERRUPTED
      state(slug, RunState.INTERRUPTED);
      interrupted++;
      item(slug, RunState.INTERRUPTED, null, "Verdict read failed: " + e.getMessage());
      emit(
          RunEvent.finished(
              slug,
              RunState.INTERRUPTED,
              null,
              "Verdict could not be read after submit — interrupted (never blind-retried)"));
      return;
    }

    Verdict verdict = VerdictReader.read(verdictText);
    String note =
        verdict == Verdict.UNKNOWN_ERROR && verdictText != null
            ? truncate(verdictText.trim(), 300)
            : null;
    try {
      journal.append(
          SubmissionJournal.JournalRecord.result(
              runId,
              sourceFile,
              slug,
              entry.language(),
              entry.codeSha256(),
              attempt,
              verdict,
              config.verdictTimeoutSeconds() * 1000L,
              note));
    } catch (Exception e) {
      emit(
          RunEvent.of(
              RunEvent.Type.WARNING,
              "Result journal append failed for " + slug + ": " + e.getMessage()));
    }
    state(slug, RunState.RESULT);
    if (verdict == Verdict.ACCEPTED) {
      accepted++;
      acceptedThisRun.add(key);
    }
    item(slug, RunState.RESULT, verdict, note);
    emit(RunEvent.finished(slug, RunState.RESULT, verdict, verdict.label()));
    rateLimiter.recordOutcome(verdict);

    // P5-3: session expiry discovered at the verdict → wait for re-login, then resume the
    // SAME problem (new attempt; the AUTH verdict above is already honestly journaled).
    if (verdict == Verdict.AUTHENTICATION_REQUIRED && reAuthTried.add(key)) {
      emit(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "Session expired mid-run (verdict)"));
      AuthState s = driver.waitForLogin(config.authWaitTimeout());
      if (s == AuthState.AUTHENTICATED) {
        emit(RunEvent.of(RunEvent.Type.AUTH_OK, "Re-authenticated — resuming " + slug));
        processProblem(entry);
        return;
      }
      stopForAuthTimeout = true;
      return;
    }

    checkStopConditions(slug);
  }

  private void checkStopConditions(String slug) {
    if (rateLimiter.consecutiveFailureLimitReached()) {
      pausedByFailureLimit = true;
      emit(
          RunEvent.of(
              RunEvent.Type.RUN_PAUSED,
              "Auto-paused after "
                  + config.maxConsecutiveFailures()
                  + " consecutive failures (last: "
                  + slug
                  + ")"));
    } else if (rateLimiter.submissionsThisRun() >= config.maxPerRun()) {
      stopForLimit = true;
      emit(
          RunEvent.of(
              RunEvent.Type.WARNING,
              "Submission cap of " + config.maxPerRun() + " reached — run stops"));
    }
  }

  private boolean stopForGate;

  private void skipAccepted(ProblemEntry entry, String reason) {
    skipped++;
    item(entry.slug(), RunState.SKIPPED, Verdict.ACCEPTED, reason);
    emit(RunEvent.finished(entry.slug(), RunState.SKIPPED, Verdict.ACCEPTED, reason));
  }

  private String problemUrl(ProblemEntry entry) {
    // Prefer the canonical LeetCode URL built from the slug; fall back to the source URL.
    if (entry.slug() != null && !entry.slug().isBlank()) {
      return "https://leetcode.com/problems/" + entry.slug() + "/";
    }
    return entry.url();
  }

  private void state(String slug, RunState s) {
    emit(RunEvent.state(slug, s));
  }

  private void item(String slug, RunState s, Verdict v, String note) {
    items.add(new RunSummary.Item(slug, s, v, note));
  }

  private void emit(RunEvent e) {
    listener.onEvent(e);
  }

  private void sleepQuietly(long ms) {
    try {
      sleep.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private RunSummary finish(RunSummary.RunOutcome outcome, String message) {
    if (stopForGate && outcome == RunSummary.RunOutcome.COMPLETED) {
      outcome = RunSummary.RunOutcome.ABORTED_GATE_DENIED;
      message = "User declined a per-problem confirmation";
    }
    int submitted = rateLimiter.submissionsThisRun();
    RunSummary summary =
        new RunSummary(
            runId, outcome, List.copyOf(items), submitted, accepted, skipped, interrupted, message);
    RunEvent.Type type =
        switch (outcome) {
          case COMPLETED -> RunEvent.Type.RUN_COMPLETED;
          case PAUSED_BY_USER, CANCELLED, ABORTED_GATE_DENIED -> RunEvent.Type.RUN_CANCELLED;
          default -> RunEvent.Type.RUN_COMPLETED;
        };
    emit(RunEvent.of(type, message == null ? "Run " + outcome : message));
    return summary;
  }

  private static String truncate(String s, int max) {
    if (s.length() <= max) {
      return s;
    }
    return s.substring(0, max) + "…";
  }

  /** Convenience for the UI: lowercase message helper kept package-visible for tests. */
  static String classifyText(Throwable t) {
    return RetryPolicy.classify(t).name().toLowerCase(Locale.ROOT);
  }
}
