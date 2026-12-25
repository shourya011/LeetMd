package com.leetmd.run;

import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.Verdict;
import java.util.Objects;
import java.util.Random;
import java.util.function.LongSupplier;

/**
 * Rate limiting and stop conditions (ARCHITECTURE §8.3): min delay with ±jitter between
 * submissions, per-run cap, consecutive-failure auto-pause. Time comes from an injectable clock so
 * every test is deterministic (TASKS P7-5).
 */
public final class RateLimiter {

  private final RunConfig config;
  private final LongSupplier nowMillis;
  private final Random jitter;

  private int submissionsThisRun;
  private int consecutiveFailures;
  private long lastSubmitAtMillis = Long.MIN_VALUE / 4;

  public RateLimiter(RunConfig config) {
    this(config, System::currentTimeMillis, new Random());
  }

  public RateLimiter(RunConfig config, LongSupplier nowMillis, Random jitter) {
    this.config = Objects.requireNonNull(config);
    this.nowMillis = Objects.requireNonNull(nowMillis);
    this.jitter = Objects.requireNonNull(jitter);
  }

  /** Submissions used so far in this run. */
  public int submissionsThisRun() {
    return submissionsThisRun;
  }

  public int consecutiveFailures() {
    return consecutiveFailures;
  }

  /** False when the per-run cap (maxPerRun) is reached — hard stop, no submit may begin. */
  public boolean tryReserveSubmission() {
    if (submissionsThisRun >= config.maxPerRun()) {
      return false;
    }
    submissionsThisRun++;
    return true;
  }

  /**
   * Millis until the next submission is allowed (min delay ± jitter, measured from the previous
   * submit). 0 when the wait is over. Deterministic for a given clock + seed.
   */
  public long millisUntilNextAllowed() {
    if (lastSubmitAtMillis == Long.MIN_VALUE / 4) {
      return 0;
    }
    long delay = nextDelayMillis();
    long elapsed = nowMillis.getAsLong() - lastSubmitAtMillis;
    return Math.max(0, delay - elapsed);
  }

  /** Base delay ± jitterPercent (bounds asserted in tests: within ±jitter% of base). */
  public long nextDelayMillis() {
    long base = config.minDelaySeconds() * 1000L;
    int jitterPct = config.jitterPercent();
    if (jitterPct <= 0 || base == 0) {
      return base;
    }
    int span = (int) (2 * jitterPct + 1); // e.g. 41 for ±20%
    int offset = jitter.nextInt(span) - jitterPct; // -20..+20
    return Math.max(0, base + base * offset / 100);
  }

  /** Marks that a submit happened right now (call as the click fires). */
  public void markSubmitted() {
    lastSubmitAtMillis = nowMillis.getAsLong();
  }

  /** Records a finished attempt; ACCEPTED resets the failure streak. */
  public void recordOutcome(Verdict verdict) {
    if (verdict == Verdict.ACCEPTED) {
      consecutiveFailures = 0;
    } else {
      consecutiveFailures++;
    }
  }

  /** True when the run must auto-pause (max consecutive failures reached). */
  public boolean consecutiveFailureLimitReached() {
    return consecutiveFailures >= config.maxConsecutiveFailures();
  }
}
