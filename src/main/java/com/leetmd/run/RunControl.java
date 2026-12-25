package com.leetmd.run;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pause/resume/cancel flags for a run (ARCHITECTURE §8 + §2 control plane). Checks happen at
 * problem boundaries and between steps — NEVER between the journal-intent and the submit click
 * (that window is atomic by design, §8.1).
 */
public final class RunControl {

  /** Thrown when cancel is observed at a safe checkpoint. */
  public static final class RunCancelledException extends Exception {
    public RunCancelledException(String message) {
      super(message);
    }
  }

  private final AtomicBoolean paused = new AtomicBoolean(false);
  private final AtomicBoolean cancelled = new AtomicBoolean(false);

  public void pause() {
    if (!cancelled.get()) {
      paused.set(true);
    }
  }

  public void resume() {
    paused.set(false);
  }

  public void cancel() {
    cancelled.set(true);
    paused.set(false); // a paused run must still honour cancel
  }

  public boolean isPaused() {
    return paused.get();
  }

  public boolean isCancelled() {
    return cancelled.get();
  }

  /** Safe checkpoint between problems/steps. */
  public void ensureNotCancelled() throws RunCancelledException {
    if (cancelled.get()) {
      throw new RunCancelledException("Run cancelled by user");
    }
  }

  /** Blocks while paused (bounded slices so cancel stays responsive). */
  public void awaitIfPaused() {
    while (paused.get() && !cancelled.get()) {
      try {
        Thread.sleep(200);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }
}
