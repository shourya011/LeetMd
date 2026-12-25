package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** About box (TASKS P9-6): identity, paths, shortcuts, disclaimer — all present. */
class AboutBoxTest {

  @Test
  void aboutTextCarriesVersionPathsShortcutsAndDisclaimer() {
    String text =
        AboutBox.text(
            "LeetMd",
            "1.2.3",
            Path.of("/home/u/.local/share/leetmd"),
            Path.of("/home/u/.local/share/leetmd/logs"),
            Path.of("/home/u/.local/share/leetmd/reports"));
    assertTrue(text.contains("LeetMd 1.2.3"), text);
    assertTrue(text.contains("/home/u/.local/share/leetmd/logs"), text);
    assertTrue(text.contains("/home/u/.local/share/leetmd/reports"), text);
    assertTrue(text.contains("Ctrl+O"), text);
    assertTrue(text.contains("Ctrl+Enter"), text);
    assertTrue(text.contains("F1"), text);
    assertTrue(text.toLowerCase().contains("unofficial"), text);
    assertTrue(text.contains("never sees your password"), text);
  }
}
