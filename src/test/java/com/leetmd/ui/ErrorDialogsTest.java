package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Error-dialog pattern (TASKS P9-6): code + message + action, one format everywhere. */
class ErrorDialogsTest {

  @Test
  void formatPutsCodeMessageAndActionInCanonicalOrder() {
    String text =
        ErrorDialogs.format(
            "E_MISSING_CODE",
            "problem #2 has no code fence",
            "Add a code block, then reload the file.");
    assertEquals(
        "E_MISSING_CODE — problem #2 has no code fence\n→ Add a code block, then reload the file.",
        text);
  }

  @Test
  void formatOmitsTheActionLineWhenThereIsNone() {
    String text = ErrorDialogs.format("RUN_START_FAILED", "chrome not found", null);
    assertEquals("RUN_START_FAILED — chrome not found", text);
    assertFalse(text.contains("→"));
  }

  @Test
  void formatToleratesBlankCodeAndMessage() {
    assertTrue(ErrorDialogs.format(null, "boom", "retry").startsWith("ERROR — boom"));
    assertTrue(ErrorDialogs.format("W_X", null, null).contains("W_X —"));
  }

  @Test
  void showIsANoOpOnHeadlessSoTestsNeverPopWindows() {
    // running in CI/headless: these must return silently instead of throwing HeadlessException
    ErrorDialogs.show(null, "E_X", "msg", "act");
    ErrorDialogs.showWarning(null, "W_X", "msg", "act");
  }
}
