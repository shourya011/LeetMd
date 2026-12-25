package com.leetmd.core.model;

import java.time.Duration;

/**
 * Immutable run parameters (ARCHITECTURE §8.3 / §10.2 settings) snapshot taken when a run starts,
 * so a mid-run settings edit cannot change the run's safety limits.
 *
 * @param runBeforeSubmit click Run before each submit (default false)
 * @param confirmationMode BATCH | PER_PROBLEM | NONE (ADR-012: default batch; NONE only by explicit
 *     user action)
 * @param minDelaySeconds minimum delay between submissions (default 20)
 * @param jitterPercent ± jitter applied to the delay (default 20)
 * @param maxPerRun hard cap of submissions in one run (default 50)
 * @param maxConsecutiveFailures auto-pause threshold (default 3)
 * @param retryMaxAttempts transient-error attempts incl. the first (default 3 = 1 + 2 retries)
 * @param retryBackoffSeconds backoff steps for retries (default 5, 15)
 * @param verdictTimeoutSeconds overall verdict poll timeout (default 120)
 * @param verdictPollMillis verdict poll interval (default 1500)
 * @param authWaitTimeoutSeconds manual-login wait (default 600)
 * @param dedupeWindowDays cross-run accepted-dedupe window (default 30)
 */
public record RunConfig(
    boolean runBeforeSubmit,
    ConfirmationMode confirmationMode,
    int minDelaySeconds,
    int jitterPercent,
    int maxPerRun,
    int maxConsecutiveFailures,
    int retryMaxAttempts,
    java.util.List<Integer> retryBackoffSeconds,
    int verdictTimeoutSeconds,
    long verdictPollMillis,
    int authWaitTimeoutSeconds,
    int dedupeWindowDays) {

  /** Confirmation gate modes (ADR-012). */
  public enum ConfirmationMode {
    BATCH,
    PER_PROBLEM,
    NONE
  }

  public RunConfig {
    if (minDelaySeconds < 0 || maxPerRun < 1 || maxConsecutiveFailures < 1) {
      throw new IllegalArgumentException(
          "unsafe run limits: minDelaySeconds="
              + minDelaySeconds
              + ", maxPerRun="
              + maxPerRun
              + ", maxConsecutiveFailures="
              + maxConsecutiveFailures);
    }
    if (retryMaxAttempts < 1 || retryBackoffSeconds == null || retryBackoffSeconds.isEmpty()) {
      throw new IllegalArgumentException("retry policy must allow at least one attempt");
    }
    if (verdictTimeoutSeconds < 1 || verdictPollMillis < 100) {
      throw new IllegalArgumentException("verdict polling bounds invalid");
    }
  }

  /** ARCHITECTURE §8.3 defaults (ADR-012). */
  public static RunConfig defaults() {
    return new RunConfig(
        false,
        ConfirmationMode.BATCH,
        20,
        20,
        50,
        3,
        3,
        java.util.List.of(5, 15),
        120,
        1500L,
        600,
        30);
  }

  public Duration verdictTimeout() {
    return Duration.ofSeconds(verdictTimeoutSeconds);
  }

  public Duration verdictPollInterval() {
    return Duration.ofMillis(verdictPollMillis);
  }

  public Duration authWaitTimeout() {
    return Duration.ofSeconds(authWaitTimeoutSeconds);
  }
}
