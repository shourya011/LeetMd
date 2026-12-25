package com.leetmd.automation.session;

import com.microsoft.playwright.Page;
import java.time.Duration;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Challenge (CAPTCHA) handover wait (TASKS P5-4, ADR-018): automation stops at a challenge,
 * notifies, and polls until the human has cleared it. This class NEVER locates, clicks, types into,
 * or otherwise interacts with anything inside a challenge — it only re-runs passive detection
 * ({@link AuthManager#detect}) until the marker disappears. A source-level audit test pins this
 * property (ChallengeHandoverTest.refersToChallengeSelectorsOnlyInAllowedFiles).
 */
public final class ChallengeHandover {

  private static final Logger log = LoggerFactory.getLogger(ChallengeHandover.class);

  private ChallengeHandover() {}

  /** Waits until no challenge marker is visible. @return true if cleared, false on timeout. */
  public static boolean awaitCleared(Page page, Duration timeout, Duration poll) {
    return awaitCleared(page, timeout, poll, System::nanoTime);
  }

  /** Test seam: injectable nano-time source (fake clock). */
  static boolean awaitCleared(Page page, Duration timeout, Duration poll, LongSupplier nanoTime) {
    long deadline = nanoTime.getAsLong() + timeout.toNanos();
    boolean announced = false;
    while (true) {
      AuthState state = AuthManager.detect(page);
      if (state != AuthState.CHALLENGE_SUSPECTED) {
        if (announced) {
          log.info("CHALLENGE_CLEARED — human solved it; automation may resume");
        }
        return true;
      }
      if (!announced) {
        log.warn(
            "CHALLENGE_DETECTED — automation paused; solve the challenge in the browser window");
        announced = true;
      }
      if (nanoTime.getAsLong() >= deadline) {
        log.warn("CHALLENGE_TIMEOUT — challenge still present after {}; aborting", timeout);
        return false;
      }
      try {
        Thread.sleep(Math.max(1, poll.toMillis()));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
  }
}
