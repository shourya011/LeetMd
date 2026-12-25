package com.leetmd.core.error;

/** A page interaction failed (selector not found, wait timed out, unexpected page state). */
public class PageInteractionException extends LeetMdException {

  public PageInteractionException(String message) {
    super(message);
  }

  public PageInteractionException(String message, Throwable cause) {
    super(message, cause);
  }
}
