package com.leetmd.run;

import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.leetmd.core.model.RunConfig;
import java.time.Duration;
import java.util.Locale;

/**
 * Transient-error retry policy (ARCHITECTURE §8.3): 2 retries with 5 s/15 s backoff for
 * navigation/network/timeout-class errors ONLY — authentication, validation, and uncertain submit
 * outcomes are never auto-retried (FR-15; uncertain → INTERRUPTED path).
 */
public final class RetryPolicy {

  /** Error classes drive retry eligibility (never retry AUTH/UNCERTAIN/VALIDATION). */
  public enum ErrorClass {
    TRANSIENT,
    VALIDATION,
    AUTH,
    UNCERTAIN
  }

  private final RunConfig config;

  public RetryPolicy(RunConfig config) {
    this.config = config;
  }

  /**
   * Classifies a failure from the automation layer. Heuristic on message content because the
   * exception types intentionally stay coarse (§9.1).
   */
  public static ErrorClass classify(Throwable e) {
    if (e instanceof ChallengeDetectedException) {
      return ErrorClass.AUTH;
    }
    if (e instanceof ProblemNotFoundException) {
      return ErrorClass.VALIDATION;
    }
    String msg = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
    if (msg.contains("uncertain") || msg.contains("submit outcome unknown")) {
      return ErrorClass.UNCERTAIN;
    }
    if (msg.contains("sign in")
        || msg.contains("log in")
        || msg.contains("authentication")
        || msg.contains("challenge")) {
      return ErrorClass.AUTH;
    }
    if (e instanceof PageInteractionException) {
      if (msg.contains("navigation")
          || msg.contains("timed out")
          || msg.contains("timeout")
          || msg.contains("network")
          || msg.contains("connection")
          || msg.contains("crash")
          || msg.contains("unreachable")) {
        return ErrorClass.TRANSIENT;
      }
      return ErrorClass.VALIDATION; // selector/editor/round-trip failures are not retry noise
    }
    return ErrorClass.VALIDATION;
  }

  /** Whether another attempt is allowed after {@code attemptsSoFar} total attempts. */
  public boolean shouldRetry(ErrorClass cls, int attemptsSoFar) {
    return cls == ErrorClass.TRANSIENT && attemptsSoFar < config.retryMaxAttempts();
  }

  /** Backoff before retry number {@code retryNumber} (1-based): 5 s, 15 s, … */
  public Duration backoff(int retryNumber) {
    var steps = config.retryBackoffSeconds();
    int idx = Math.min(Math.max(retryNumber, 1), steps.size()) - 1;
    return Duration.ofSeconds(steps.get(idx));
  }
}
