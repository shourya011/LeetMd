package com.leetmd.ui;

import com.leetmd.persist.AppDirectories;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Open-folder / open-file affordances (TASKS P9-5): every path handed to the OS comes from {@link
 * AppDirectories} (logs/data) or is verified to live under the report directory — there is
 * deliberately no API that browses an arbitrary path. The actual OS integration is an injectable
 * {@link Browser} so the rules are testable headless.
 */
public final class FolderOpener {

  /** OS integration seam: production uses {@link #desktopBrowser()}. */
  @FunctionalInterface
  public interface Browser {
    void open(Path path) throws IOException;
  }

  private FolderOpener() {}

  /**
   * Returns {@code candidate} normalized, or throws — it must live inside {@code base} (no {@code
   * ..} escapes, no sibling directories, no symlinked-out tricks in the normalized form).
   */
  public static Path requireUnder(Path base, Path candidate) {
    Path normalizedBase = base.toAbsolutePath().normalize();
    Path normalizedCandidate = candidate.toAbsolutePath().normalize();
    if (!normalizedCandidate.startsWith(normalizedBase)) {
      throw new IllegalArgumentException(
          "Refusing to open a path outside " + normalizedBase + ": " + normalizedCandidate);
    }
    return normalizedCandidate;
  }

  /** Opens a generated report file (must be inside the app's report directory). */
  public static void openReport(AppDirectories dirs, Path reportFile, Browser browser)
      throws IOException {
    browser.open(requireUnder(dirs.reportDir(), reportFile));
  }

  /** Opens the logs folder. */
  public static void openLogs(AppDirectories dirs, Browser browser) throws IOException {
    browser.open(dirs.logDir().toAbsolutePath().normalize());
  }

  /** Opens the data folder (journal, settings, browser profile). */
  public static void openData(AppDirectories dirs, Browser browser) throws IOException {
    browser.open(dirs.dataDir().toAbsolutePath().normalize());
  }

  /** Production browser: {@link java.awt.Desktop#open}, guarded for headless/minimal systems. */
  public static Browser desktopBrowser() {
    return path -> {
      if (!java.awt.Desktop.isDesktopSupported()
          || !java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
        throw new IOException("This system does not support opening folders from apps");
      }
      java.awt.Desktop.getDesktop().open(path.toFile());
    };
  }
}
