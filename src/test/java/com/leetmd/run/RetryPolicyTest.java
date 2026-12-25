package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.leetmd.core.model.RunConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Retry classification + backoff (ARCHITECTURE §8.3, TASKS P7-5). */
class RetryPolicyTest {

  private final RetryPolicy policy = new RetryPolicy(RunConfig.defaults());

  @Test
  void navigationAndTimeoutErrorsAreTransient() {
    assertEquals(
        RetryPolicy.ErrorClass.TRANSIENT,
        RetryPolicy.classify(
            new PageInteractionException("Navigation to https://x failed: timeout")));
    assertEquals(
        RetryPolicy.ErrorClass.TRANSIENT,
        RetryPolicy.classify(new PageInteractionException("element timed out after 30000ms")));
    assertEquals(
        RetryPolicy.ErrorClass.TRANSIENT,
        RetryPolicy.classify(new PageInteractionException("connection reset by peer")));
  }

  @Test
  void selectorAndEditorErrorsAreValidationNeverRetried() {
    assertEquals(
        RetryPolicy.ErrorClass.VALIDATION,
        RetryPolicy.classify(
            new PageInteractionException(
                "Code insert via FILL did not round-trip (read back 3 chars)")));
    assertEquals(
        RetryPolicy.ErrorClass.VALIDATION,
        RetryPolicy.classify(new PageInteractionException("Language \"Rust\" not found")));
    assertFalse(policy.shouldRetry(RetryPolicy.ErrorClass.VALIDATION, 1));
  }

  @Test
  void authAndChallengeErrorsAreNeverRetried() {
    assertEquals(
        RetryPolicy.ErrorClass.AUTH,
        RetryPolicy.classify(new ChallengeDetectedException("CAPTCHA shown")));
    assertEquals(
        RetryPolicy.ErrorClass.AUTH,
        RetryPolicy.classify(new PageInteractionException("please sign in to continue")));
    assertFalse(policy.shouldRetry(RetryPolicy.ErrorClass.AUTH, 1));
  }

  @Test
  void notFoundIsValidation() {
    assertEquals(
        RetryPolicy.ErrorClass.VALIDATION,
        RetryPolicy.classify(new ProblemNotFoundException("No problem title appeared")));
  }

  @Test
  void uncertainSubmitIsNeverRetried() {
    assertEquals(
        RetryPolicy.ErrorClass.UNCERTAIN,
        RetryPolicy.classify(
            new PageInteractionException("submit outcome unknown after click — network lost")));
    assertFalse(policy.shouldRetry(RetryPolicy.ErrorClass.UNCERTAIN, 1));
  }

  @Test
  void transientRetriesExhaustAtConfiguredAttempts() {
    // defaults: 3 attempts total (1 + 2 retries)
    assertTrue(policy.shouldRetry(RetryPolicy.ErrorClass.TRANSIENT, 1));
    assertTrue(policy.shouldRetry(RetryPolicy.ErrorClass.TRANSIENT, 2));
    assertFalse(policy.shouldRetry(RetryPolicy.ErrorClass.TRANSIENT, 3), "cap reached");
    assertFalse(policy.shouldRetry(RetryPolicy.ErrorClass.TRANSIENT, 4));
  }

  @Test
  void backoffStepsAreFiveAndFifteenSeconds() {
    assertEquals(Duration.ofSeconds(5), policy.backoff(1));
    assertEquals(Duration.ofSeconds(15), policy.backoff(2));
    assertEquals(Duration.ofSeconds(15), policy.backoff(99), "clamped to last step");
  }
}
