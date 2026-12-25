package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.run.ConfirmationGate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Confirmation dialogs (TASKS P9-2): approve/deny paths, message content, fail-closed default. */
class SwingConfirmationGateTest {

  @Test
  void approvedBatchPassesThroughWithCountInMessage() throws Exception {
    List<String> asked = new ArrayList<>();
    SwingConfirmationGate gate =
        new SwingConfirmationGate(
            msg -> {
              asked.add(msg);
              return true;
            });
    assertDoesNotThrow(() -> gate.confirmBatch(manifest(3)));
    assertEquals(1, asked.size());
    assertTrue(asked.get(0).contains("3 problem(s)"), asked.get(0));
    assertTrue(asked.get(0).contains("problems.md"), asked.get(0));
  }

  @Test
  void declinedBatchThrowsGateDenied() {
    SwingConfirmationGate gate = new SwingConfirmationGate(msg -> false);
    ConfirmationGate.GateDeniedException e =
        assertThrows(
            ConfirmationGate.GateDeniedException.class, () -> gate.confirmBatch(manifest(1)));
    assertTrue(e.getMessage().contains("declined"), e.getMessage());
  }

  @Test
  void perProblemPromptNamesTheProblemAndDeniesCleanly() throws Exception {
    List<String> asked = new ArrayList<>();
    SwingConfirmationGate gate =
        new SwingConfirmationGate(
            msg -> {
              asked.add(msg);
              return false;
            });
    ProblemEntry entry = entry(0, "two-sum");
    ConfirmationGate.GateDeniedException e =
        assertThrows(ConfirmationGate.GateDeniedException.class, () -> gate.confirmProblem(entry));
    assertEquals(1, asked.size());
    assertTrue(asked.get(0).contains("two-sum"), asked.get(0));
    assertTrue(asked.get(0).contains("Two Sum"), asked.get(0));
    assertTrue(e.getMessage().contains("two-sum"), e.getMessage());
  }

  private static ProblemEntry entry(int idx, String slug) {
    return new ProblemEntry(
        idx,
        "Two Sum",
        slug,
        SlugResolver.Source.URL,
        "https://leetcode.com/problems/" + slug + "/",
        "java",
        "Java",
        "class Solution {}",
        "sha-" + slug,
        "Easy",
        "array",
        null,
        Map.of(),
        ProblemEntry.EntryStatus.OK);
  }

  private static Manifest manifest(int entries) {
    List<ProblemEntry> list = new ArrayList<>();
    for (int i = 0; i < entries; i++) {
      list.add(entry(i, "slug-" + i));
    }
    return new Manifest("problems.md", Instant.parse("2026-12-24T00:00:00Z"), list, List.of());
  }
}
