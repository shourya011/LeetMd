package com.leetmd.core.error;

/**
 * Root of the checked exception taxonomy (ARCHITECTURE.md §9.1). Every expected, user-meaningful
 * failure in LeetMd is a subclass; anything else reaching a boundary is an {@code
 * UnexpectedException} handled by the global handler.
 */
public class LeetMdException extends Exception {

  public LeetMdException(String message) {
    super(message);
  }

  public LeetMdException(String message, Throwable cause) {
    super(message, cause);
  }
}
