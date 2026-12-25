package com.leetmd.core.model;

/**
 * One parser/validator diagnostic. {@code sectionIndex} is the 0-based problem index or {@link
 * #FILE_LEVEL}; {@code line} is 1-based or {@code -1} when unknown.
 */
public record Diagnostic(
    Severity severity, String code, String message, int sectionIndex, String title, int line) {

  /** Marker for file-level (not section-specific) diagnostics. */
  public static final int FILE_LEVEL = -1;

  public static Diagnostic error(
      ErrorCode code, int sectionIndex, String title, int line, String message) {
    return new Diagnostic(Severity.ERROR, code.name(), message, sectionIndex, title, line);
  }

  public static Diagnostic warning(
      WarningCode code, int sectionIndex, String title, int line, String message) {
    return new Diagnostic(Severity.WARNING, code.name(), message, sectionIndex, title, line);
  }

  public static Diagnostic fileError(ErrorCode code, String message) {
    return new Diagnostic(Severity.ERROR, code.name(), message, FILE_LEVEL, null, -1);
  }

  public static Diagnostic fileWarning(WarningCode code, String message) {
    return new Diagnostic(Severity.WARNING, code.name(), message, FILE_LEVEL, null, -1);
  }

  public boolean isError() {
    return severity == Severity.ERROR;
  }

  /** Human-readable prefix used in previews and reports. */
  public String formatted() {
    String where =
        sectionIndex == FILE_LEVEL
            ? (line > 0 ? "line " + line : "file")
            : "problem #"
                + (sectionIndex + 1)
                + (title == null ? "" : " (" + title + ")")
                + (line > 0 ? ", line " + line : "");
    return severity + " " + code + " — " + where + ": " + message;
  }
}
