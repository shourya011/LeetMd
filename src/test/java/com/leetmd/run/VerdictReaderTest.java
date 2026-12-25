package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.leetmd.core.model.Verdict;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** ARCHITECTURE §9.3 mapping table + near-miss variants (TASKS P7-4). */
class VerdictReaderTest {

  static Stream<Arguments> table() {
    return Stream.of(
        Arguments.of("Accepted", Verdict.ACCEPTED),
        Arguments.of("Wrong Answer", Verdict.WRONG_ANSWER),
        Arguments.of("Time Limit Exceeded", Verdict.TIME_LIMIT_EXCEEDED),
        Arguments.of("Memory Limit Exceeded", Verdict.MEMORY_LIMIT_EXCEEDED),
        Arguments.of("Runtime Error", Verdict.RUNTIME_ERROR),
        Arguments.of("Compilation Error", Verdict.COMPILATION_ERROR),
        Arguments.of("Submission Failed", Verdict.SUBMISSION_FAILED),
        Arguments.of("Please sign in to continue", Verdict.AUTHENTICATION_REQUIRED),
        Arguments.of("404 — Page not found", Verdict.PROBLEM_NOT_FOUND),
        Arguments.of("some totally unparsable judge output", Verdict.UNKNOWN_ERROR));
  }

  @ParameterizedTest
  @MethodSource("table")
  void mapsSpecTableRows(String raw, Verdict expected) {
    assertEquals(expected, VerdictReader.read(raw), "raw=" + raw);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "Time Limit Exceeded*",
        "  Accepted  ",
        "ACCEPTED",
        "Submission Result: Wrong Answer",
        "★ Wrong Answer ★",
        "Memory Limit Exceeded!!!",
        "Compilation Error — see details",
        "Not Found"
      })
  void handlesNearMissVariants(String raw) {
    Verdict v = VerdictReader.read(raw);
    org.junit.jupiter.api.Assertions.assertNotEquals(
        Verdict.UNKNOWN_ERROR, v, "must not fall through for: " + raw);
  }

  @Test
  void blankMeansPollingTimeoutToSubmissionFailed() {
    assertEquals(Verdict.SUBMISSION_FAILED, VerdictReader.read(null));
    assertEquals(Verdict.SUBMISSION_FAILED, VerdictReader.read(""));
    assertEquals(Verdict.SUBMISSION_FAILED, VerdictReader.read("   \n\t "));
  }

  @Test
  void everyVerdictValueIsReachable() {
    // guards the enum ↔ mapping-table bijection (§9.3 covers all 10)
    for (Verdict v : Verdict.values()) {
      boolean reachable =
          switch (v) {
            case ACCEPTED -> VerdictReader.read("Accepted") == v;
            case WRONG_ANSWER -> VerdictReader.read("Wrong Answer") == v;
            case TIME_LIMIT_EXCEEDED -> VerdictReader.read("Time Limit Exceeded") == v;
            case MEMORY_LIMIT_EXCEEDED -> VerdictReader.read("Memory Limit Exceeded") == v;
            case RUNTIME_ERROR -> VerdictReader.read("Runtime Error") == v;
            case COMPILATION_ERROR -> VerdictReader.read("Compilation Error") == v;
            case SUBMISSION_FAILED -> VerdictReader.read("Submission Failed") == v;
            case AUTHENTICATION_REQUIRED -> VerdictReader.read("please sign in") == v;
            case PROBLEM_NOT_FOUND -> VerdictReader.read("404") == v;
            case UNKNOWN_ERROR -> VerdictReader.read("banana split output") == v;
          };
      org.junit.jupiter.api.Assertions.assertTrue(reachable, "unreachable verdict " + v);
    }
    assertEquals(10, Verdict.values().length, "BRIEF §7 pins 10 verdicts");
  }

  @Test
  void successGateOnlyForAccepted() {
    org.junit.jupiter.api.Assertions.assertTrue(Verdict.ACCEPTED.isSuccess());
    for (Verdict v : Verdict.values()) {
      if (v != Verdict.ACCEPTED) {
        org.junit.jupiter.api.Assertions.assertFalse(v.isSuccess(), v.name());
      }
    }
  }
}
