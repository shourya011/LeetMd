package com.leetmd.core.error;

/** The local browser could not be started (missing browser, missing libs, profile in use). */
public class BrowserLaunchException extends LeetMdException {

  public BrowserLaunchException(String message) {
    super(message);
  }

  public BrowserLaunchException(String message, Throwable cause) {
    super(message, cause);
  }
}
