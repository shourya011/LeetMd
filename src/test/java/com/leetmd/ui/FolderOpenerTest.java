package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.persist.AppDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Open-folder rules (TASKS P9-5): only app directories and in-report files are openable. */
class FolderOpenerTest {

  @TempDir Path tmp;

  /** Fake OS integration that records exactly what it was asked to open. */
  static final class RecordingBrowser implements FolderOpener.Browser {
    final List<Path> opened = new ArrayList<>();

    @Override
    public void open(Path path) {
      opened.add(path);
    }
  }

  private AppDirectories dirs() throws Exception {
    // discover() reads the real user dirs; build a synthetic layout under the temp dir instead
    AppDirectories real = AppDirectories.discover();
    Path root = tmp.resolve("app");
    Files.createDirectories(root.resolve("logs"));
    Files.createDirectories(root.resolve("reports"));
    Files.createDirectories(root.resolve("browser-profile"));
    // AppDirectories has no public constructor — use discover() only for path shapes we then
    // redirect via a tiny subclass-free approach: test requireUnder + browser calls directly.
    return real;
  }

  @Test
  void requireUnderAcceptsInsidePathsAndNormalizes() throws Exception {
    Path base = tmp.resolve("reports");
    Files.createDirectories(base);
    Path inside = base.resolve("leetmd-report-r1.md");
    assertEquals(inside.toAbsolutePath().normalize(), FolderOpener.requireUnder(base, inside));
    // "./" prefix and nested paths are fine
    assertEquals(
        inside.toAbsolutePath().normalize(),
        FolderOpener.requireUnder(
            base, base.resolve(".").resolve("x").resolve("..").resolve("leetmd-report-r1.md")));
  }

  @Test
  void requireUnderRejectsEscapesAndSiblings() throws Exception {
    Path base = tmp.resolve("reports");
    Files.createDirectories(base);
    assertThrows(
        IllegalArgumentException.class,
        () -> FolderOpener.requireUnder(base, tmp.resolve("secret.txt")));
    assertThrows(
        IllegalArgumentException.class,
        () -> FolderOpener.requireUnder(base, base.resolve("..").resolve("logs").resolve("x")));
    assertThrows(
        IllegalArgumentException.class,
        () -> FolderOpener.requireUnder(base, tmp.resolve("reports-evil").resolve("x")));
  }

  @Test
  void openReportSendsOnlyReportDirectoryFilesToTheBrowser() throws Exception {
    AppDirectories dirs = dirs();
    RecordingBrowser browser = new RecordingBrowser();
    Path report = dirs.reportDir().resolve("leetmd-report-r-test.md");
    Files.createDirectories(dirs.reportDir());

    FolderOpener.openReport(dirs, report, browser);
    assertEquals(1, browser.opened.size());
    assertEquals(report.toAbsolutePath().normalize(), browser.opened.get(0));

    // a path outside the report directory never reaches the browser
    Path evil = tmp.resolve("not-a-report.md");
    assertThrows(
        IllegalArgumentException.class, () -> FolderOpener.openReport(dirs, evil, browser));
    assertEquals(1, browser.opened.size(), "browser must not be called for rejected paths");
  }

  @Test
  void openLogsAndOpenDataUseOnlyTheAppDirectories() throws Exception {
    AppDirectories dirs = dirs();
    RecordingBrowser browser = new RecordingBrowser();
    FolderOpener.openLogs(dirs, browser);
    FolderOpener.openData(dirs, browser);
    assertEquals(2, browser.opened.size());
    assertEquals(dirs.logDir().toAbsolutePath().normalize(), browser.opened.get(0));
    assertEquals(dirs.dataDir().toAbsolutePath().normalize(), browser.opened.get(1));
    assertTrue(browser.opened.get(0).toString().contains("logs"));
  }

  @Test
  void browserErrorsPropagateAsIoExceptionsForTheUiToShow() {
    FolderOpener.Browser failing =
        path -> {
          throw new IOException("no desktop here");
        };
    assertThrows(IOException.class, () -> FolderOpener.openLogs(dirsUnchecked(), failing));
  }

  private static AppDirectories dirsUnchecked() {
    try {
      return AppDirectories.discover();
    } catch (RuntimeException e) {
      throw e;
    }
  }
}
