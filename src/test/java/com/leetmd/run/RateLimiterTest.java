package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.Verdict;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** Deterministic fake-clock tests for §8.3 limits (TASKS P7-5). */
class RateLimiterTest {

  private static RunConfig cfg(int minDelay, int maxPerRun, int maxFail) {
    return new RunConfig(
        false,
        RunConfig.ConfirmationMode.BATCH,
        minDelay,
        20,
        maxPerRun,
        maxFail,
        3,
        java.util.List.of(5, 15),
        120,
        1500L,
        600,
        30);
  }

  @Test
  void jitterStaysWithinConfiguredBounds() {
    AtomicLong clock = new AtomicLong(0);
    RateLimiter limiter = new RateLimiter(cfg(20, 50, 3), clock::get, new Random(42));
    long base = 20_000;
    for (int i = 0; i < 500; i++) {
      long d = limiter.nextDelayMillis();
      assertTrue(d >= base - base * 20 / 100, "lower bound: " + d);
      assertTrue(d <= base + base * 20 / 100, "upper bound: " + d);
    }
  }

  @Test
  void firstSubmissionNeedsNoWait() {
    AtomicLong clock = new AtomicLong(1000);
    RateLimiter limiter = new RateLimiter(cfg(20, 50, 3), clock::get, new Random(1));
    assertEquals(0, limiter.millisUntilNextAllowed());
  }

  @Test
  void waitShrinksAsClockAdvances() {
    AtomicLong clock = new AtomicLong(0);
    RateLimiter limiter = new RateLimiter(cfg(20, 50, 3), clock::get, new Random(7));
    limiter.markSubmitted();
    long first = limiter.millisUntilNextAllowed();
    assertTrue(first >= 16_000 && first <= 24_000, "fresh delay: " + first);
    clock.addAndGet(10_000);
    long second = limiter.millisUntilNextAllowed();
    assertTrue(second < first, "delay shrinks over time");
    clock.addAndGet(30_000);
    assertEquals(0, limiter.millisUntilNextAllowed(), "wait satisfied");
  }

  @Test
  void perRunCapStopsReservations() {
    AtomicLong clock = new AtomicLong(0);
    RateLimiter limiter = new RateLimiter(cfg(0, 3, 3), clock::get, new Random(1));
    assertTrue(limiter.tryReserveSubmission());
    assertTrue(limiter.tryReserveSubmission());
    assertTrue(limiter.tryReserveSubmission());
    assertFalse(limiter.tryReserveSubmission(), "maxPerRun=3 hard stop");
    assertEquals(3, limiter.submissionsThisRun());
  }

  @Test
  void consecutiveFailureLimitTrips() {
    AtomicLong clock = new AtomicLong(0);
    RateLimiter limiter = new RateLimiter(cfg(0, 50, 3), clock::get, new Random(1));
    limiter.recordOutcome(Verdict.WRONG_ANSWER);
    limiter.recordOutcome(Verdict.COMPILATION_ERROR);
    assertFalse(limiter.consecutiveFailureLimitReached());
    limiter.recordOutcome(Verdict.UNKNOWN_ERROR);
    assertTrue(limiter.consecutiveFailureLimitReached(), "3 failures → auto-pause");
    limiter.recordOutcome(Verdict.ACCEPTED);
    assertFalse(limiter.consecutiveFailureLimitReached(), "Accepted resets the streak");
    assertEquals(0, limiter.consecutiveFailures());
  }
}
