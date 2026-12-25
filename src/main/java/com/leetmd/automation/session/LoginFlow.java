package com.leetmd.automation.session;

import com.microsoft.playwright.Page;
import java.time.Duration;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Interactive manual-login wait flow (TASKS P5-2, FR-06): LeetMd never handles credentials — it
 * emits AUTH_NEEDED, polls {@link AuthManager#detect} until the human finishes logging in, and
 * aborts cleanly on timeout or challenge. Until the UI prompt surface lands (P9-1), a log-only
 * listener is the shipped behaviour (documented stub, no fake UI).
 *
 * <p>Poll loop is driven by an injectable nano-time source so tests run on a fake clock.
 */
public final class LoginFlow {

  private static final Logger log = LoggerFactory.getLogger(LoginFlow.class);

  /** Events surfaced to the UI (Phase 9) or, until then, to the log. */
  public interface Listener {
    /** Emitted once when an anonymous session must be signed in by the human. */
    void onAuthNeeded();

    /** The human finished logging in — automation may proceed. */
    void onAuthenticated();

    /** A challenge appeared instead of login — stop (ADR-018). */
    void onChallenge();

    /** The wait timed out — abort cleanly. */
    void onTimeout();
  }

  /** Log-only listener (no cookie values are ever logged — AuthState is presence-only). */
  public static final Listener LOG_ONLY =
      new Listener() {
        @Override
        public void onAuthNeeded() {
          log.info("AUTH_NEEDED — please sign in to LeetCode in the browser window (waiting)");
        }

        @Override
        public void onAuthenticated() {
          log.info("AUTH_OK — signed-in session detected, proceeding");
        }

        @Override
        public void onChallenge() {
          log.warn("AUTH_CHALLENGE — security challenge detected; automation paused (ADR-018)");
        }

        @Override
        public void onTimeout() {
          log.warn("AUTH_TIMEOUT — login wait expired; run aborted cleanly");
        }
      };

  /** Outcome of the wait. */
  public record Result(AuthState finalState, long waitedMillis) {}

  /** Production entry: real clock, given timeout and poll interval. */
  public static Result waitForLogin(Page page, Duration timeout, Duration poll, Listener listener) {
    return waitForLogin(page, timeout, poll, listener, System::nanoTime);
  }

  /** Test seam: injectable nano-time source (fake clock). */
  static Result waitForLogin(
      Page page, Duration timeout, Duration poll, Listener listener, LongSupplier nanoTime) {
    long start = nanoTime.getAsLong();
    long deadline = start + timeout.toNanos();
    listener.onAuthNeeded();
    while (true) {
      AuthState state = AuthManager.detect(page);
      long waited = (nanoTime.getAsLong() - start) / 1_000_000;
      switch (state) {
        case AUTHENTICATED -> {
          listener.onAuthenticated();
          return new Result(state, waited);
        }
        case CHALLENGE_SUSPECTED -> {
          listener.onChallenge();
          return new Result(state, waited);
        }
        case ANONYMOUS -> {
          if (nanoTime.getAsLong() >= deadline) {
            listener.onTimeout();
            return new Result(AuthState.ANONYMOUS, waited);
          }
          sleepQuietly(poll.toMillis());
        }
      }
    }
  }

  private static void sleepQuietly(long ms) {
    try {
      Thread.sleep(Math.max(1, ms));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
