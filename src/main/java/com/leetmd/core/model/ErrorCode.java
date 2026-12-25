package com.leetmd.core.model;

/**
 * All parser/validator error codes — the single source of truth mirroring PROJECT_BRIEF §8.7.
 * Adding a code here requires updating PROJECT_BRIEF §8.7 and TESTING.md §4 (cross-check test
 * exists: DiagnosticCodeTest).
 */
public enum ErrorCode {
  E_BAD_ENCODING,
  E_TOO_LARGE,
  E_TOO_MANY_PROBLEMS,
  E_NO_PROBLEMS,
  E_MISSING_CODE,
  E_EMPTY_CODE,
  E_MISSING_LANGUAGE,
  E_UNSUPPORTED_LANGUAGE,
  E_LANGUAGE_CONFLICT,
  E_BAD_URL,
  E_DUP_METADATA,
  E_SECTION_EMPTY
}
