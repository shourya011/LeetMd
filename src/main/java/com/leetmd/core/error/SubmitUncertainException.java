package com.leetmd.core.error;

/**
 * The submit click was sent but the outcome is unknown (navigation lost, network error right after
 * the click). Treated as INTERRUPTED (ARCHITECTURE §8.1): NEVER blind-retried (FR-15) — the
 * dangling journal intent forces explicit user resolution.
 */
public class SubmitUncertainException extends LeetMdException {

  public SubmitUncertainException(String message) {
    super(message);
  }

  public SubmitUncertainException(String message, Throwable cause) {
    super(message, cause);
  }
}
