package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.leetmd.core.model.RunConfig;
import org.junit.jupiter.api.Test;

/** Defaults are spec-pinned (ARCHITECTURE §8.3 / ADR-012) — this test is the pin. */
class RunConfigTest {

  @Test
  void defaultsMatchArchitectureSpec() {
    RunConfig d = RunConfig.defaults();
    assertEquals(false, d.runBeforeSubmit());
    assertEquals(RunConfig.ConfirmationMode.BATCH, d.confirmationMode());
    assertEquals(20, d.minDelaySeconds());
    assertEquals(20, d.jitterPercent());
    assertEquals(50, d.maxPerRun());
    assertEquals(3, d.maxConsecutiveFailures());
    assertEquals(3, d.retryMaxAttempts());
    assertEquals(java.util.List.of(5, 15), d.retryBackoffSeconds());
    assertEquals(120, d.verdictTimeoutSeconds());
    assertEquals(1500L, d.verdictPollMillis());
    assertEquals(600, d.authWaitTimeoutSeconds());
    assertEquals(30, d.dedupeWindowDays());
    assertEquals(120, d.verdictTimeout().getSeconds());
    assertEquals(600, d.authWaitTimeout().getSeconds());
  }

  @Test
  void unsafeLimitsAreRejected() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new RunConfig(
                false,
                RunConfig.ConfirmationMode.BATCH,
                20,
                20,
                0,
                3,
                3,
                java.util.List.of(5),
                120,
                1500L,
                600,
                30),
        "maxPerRun must be >= 1");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new RunConfig(
                false,
                RunConfig.ConfirmationMode.BATCH,
                -1,
                20,
                50,
                3,
                3,
                java.util.List.of(5),
                120,
                1500L,
                600,
                30),
        "negative delay rejected");
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new RunConfig(
                false,
                RunConfig.ConfirmationMode.BATCH,
                20,
                20,
                50,
                3,
                0,
                java.util.List.of(),
                120,
                1500L,
                600,
                30),
        "zero attempts rejected");
  }
}
