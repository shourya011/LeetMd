package com.leetmd.core.error;

/** Local persistence failure (settings, journal, report files) — ARCHITECTURE.md §9.1. */
public class PersistenceException extends LeetMdException {

  public PersistenceException(String message) {
    super(message);
  }

  public PersistenceException(String message, Throwable cause) {
    super(message, cause);
  }
}
