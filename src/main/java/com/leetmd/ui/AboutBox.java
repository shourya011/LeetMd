package com.leetmd.ui;

import java.nio.file.Path;

/**
 * About-box copy (TASKS P9-6): identity, data locations, the unofficial-tool disclaimer, and the
 * keyboard shortcut list — built as a pure string so it is testable without a display.
 */
public final class AboutBox {

  private AboutBox() {}

  /** The full About text. */
  public static String text(
      String name, String version, Path dataDir, Path logDir, Path reportDir) {
    return name
        + " "
        + version
        + "\n\n"
        + "Data:     "
        + dataDir
        + "\nLogs:     "
        + logDir
        + "\nReports:  "
        + reportDir
        + "\n\n"
        + "Shortcuts: Ctrl+O open file · Ctrl+Enter start · Ctrl+, settings · F1 this box\n"
        + "\n"
        + "Unofficial helper — not affiliated with or endorsed by LeetCode.\n"
        + "Your credentials stay on LeetCode; this app never sees your password.";
  }
}
