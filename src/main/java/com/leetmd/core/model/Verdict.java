package com.leetmd.core.model;

/**
 * Final verdict for one submission attempt (PROJECT_BRIEF §7 — the enum's names/labels are
 * spec-pinned; DiagnosticCodeTest-style cross-checks keep them honest).
 */
public enum Verdict {
  ACCEPTED("Accepted"),
  WRONG_ANSWER("Wrong Answer"),
  TIME_LIMIT_EXCEEDED("Time Limit Exceeded"),
  MEMORY_LIMIT_EXCEEDED("Memory Limit Exceeded"),
  RUNTIME_ERROR("Runtime Error"),
  COMPILATION_ERROR("Compilation Error"),
  SUBMISSION_FAILED("Submission Failed"),
  AUTHENTICATION_REQUIRED("Authentication Required"),
  PROBLEM_NOT_FOUND("Problem Not Found"),
  UNKNOWN_ERROR("Unknown Error");

  private final String label;

  Verdict(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }

  /** Success gate: only ACCEPTED may ever trigger a submit (and only when enabled). */
  public boolean isSuccess() {
    return this == ACCEPTED;
  }
}
