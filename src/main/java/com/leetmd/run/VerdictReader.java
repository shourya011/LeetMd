package com.leetmd.run;

import com.leetmd.core.model.Verdict;
import java.util.Locale;

/**
 * Maps raw judge text to a {@link Verdict} (ARCHITECTURE §9.3 mapping table). Case-insensitive,
 * decoration-stripped ("Time Limit Exceeded*" near-misses). Non-blank but unparsable text →
 * UNKNOWN_ERROR (raw text is preserved by the caller in the journal note); blank/no text (polling
 * timeout) → SUBMISSION_FAILED (§8: "polling timeout maps to Submission Failed").
 */
public final class VerdictReader {

  private VerdictReader() {}

  public static Verdict read(String rawText) {
    if (rawText == null || normalize(rawText).isEmpty()) {
      return Verdict.SUBMISSION_FAILED;
    }
    String t = normalize(rawText);
    // ordered longest/most-specific first
    if (t.contains("wrong answer")) {
      return Verdict.WRONG_ANSWER;
    }
    if (t.contains("time limit exceeded")) {
      return Verdict.TIME_LIMIT_EXCEEDED;
    }
    if (t.contains("memory limit exceeded")) {
      return Verdict.MEMORY_LIMIT_EXCEEDED;
    }
    if (t.contains("runtime error")) {
      return Verdict.RUNTIME_ERROR;
    }
    if (t.contains("compilation error") || t.contains("compile error")) {
      return Verdict.COMPILATION_ERROR;
    }
    if (t.contains("submission failed")) {
      return Verdict.SUBMISSION_FAILED;
    }
    if (t.contains("problem not found")
        || t.contains("page not found")
        || t.contains("not found")
        || t.contains("404")) {
      return Verdict.PROBLEM_NOT_FOUND;
    }
    if (t.contains("please sign in")
        || t.contains("sign in to")
        || t.contains("log in")
        || t.contains("login required")
        || t.contains("authentication")) {
      return Verdict.AUTHENTICATION_REQUIRED;
    }
    if (t.contains("accepted")) {
      return Verdict.ACCEPTED;
    }
    return Verdict.UNKNOWN_ERROR;
  }

  /** Lowercase, strip decorations, collapse whitespace (§9.3 near-miss handling). */
  static String normalize(String raw) {
    String s = raw.toLowerCase(Locale.ROOT);
    // remove everything that is not a letter, digit, or whitespace, then collapse
    s = s.replaceAll("[^a-z0-9\\s]", " ");
    return s.replaceAll("\\s+", " ").trim();
  }
}
