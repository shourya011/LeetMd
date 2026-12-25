package com.leetmd.app;

import com.formdev.flatlaf.FlatLightLaf;
import com.leetmd.automation.BrowserSubmissionDriver;
import com.leetmd.automation.session.BrowserSession;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.Settings;
import com.leetmd.persist.AppDirectories;
import com.leetmd.persist.SettingsStore;
import com.leetmd.persist.SubmissionJournal;
import com.leetmd.run.RunSummary;
import com.leetmd.run.SubmissionDriver;
import com.leetmd.ui.MainWindow;
import com.leetmd.ui.RunPanel;
import com.leetmd.ui.SwingConfirmationGate;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Composition root (ARCHITECTURE.md §15, ADR-024): constructs and connects all long-lived objects
 * explicitly — no DI framework, no reflection wiring.
 */
public final class AppWiring {

  private static final Logger LOG = LoggerFactory.getLogger(AppWiring.class);

  private final AppDirectories dirs;
  private final SettingsStore settingsStore;
  private Settings settings;
  private MainWindow mainWindow;
  private boolean settingsResetNoticed;

  public AppWiring(AppDirectories dirs) {
    this.dirs = dirs;
    this.settingsStore = new SettingsStore(dirs.dataDir());
  }

  /** Loads settings, installs the look and feel, and shows the main window. */
  public void start() {
    SettingsStore.LoadResult loaded = settingsStore.load();
    this.settings = loaded.settings();
    this.settingsResetNoticed = loaded.resetFromBackup();
    if (loaded.resetFromBackup()) {
      LOG.warn("Settings were reset to defaults ({})", loaded.reason());
    } else {
      LOG.info("Settings loaded ({})", loaded.reason());
    }
    applyLookAndFeel();
    mainWindow = new MainWindow(this);
    mainWindow.setStartHandler(this::startRun);
    mainWindow.setVisible(true);
    LOG.info("{} started — data dir: {}", AppInfo.displayName(), dirs.dataDir());
  }

  /** Opens the settings dialog (P9-3); valid values replace + persist immediately. */
  public void openSettings(java.awt.Component parent) {
    com.leetmd.ui.SettingsDialog dialog =
        new com.leetmd.ui.SettingsDialog(
            parent,
            settings,
            newSettings -> {
              replaceSettings(newSettings);
              try {
                settingsStore.save(newSettings);
                LOG.info("Settings saved by user");
              } catch (com.leetmd.core.error.PersistenceException e) {
                // the dialog shows this message; the in-memory settings are already replaced
                throw new IllegalStateException(e.getMessage(), e);
              }
            });
    dialog.setVisible(true);
  }

  /** Builds and launches one {@link RunSession} for the chosen manifest (Start or Retry). */
  private void startRun(Manifest manifest) {
    try {
      BrowserSession browser =
          new BrowserSession(
              new BrowserSession.LaunchSpec(
                  dirs.profileDir(), settings.browser.channel, settings.browser.headless));
      browser.launch();
      SubmissionDriver driver = new BrowserSubmissionDriver(browser, Duration.ofSeconds(30));
      String runId = newRunId();

      RunConfig config = runConfigFromSettings();
      RunSession session =
          new RunSession(
              manifest,
              config,
              this::openJournal,
              driver,
              new SwingConfirmationGate(),
              runId,
              manifest.sourceFile(),
              event -> LOG.debug("run {}: {} {}", runId, event.type(), event.slug()));

      RunPanel panel = new RunPanel(session.progress(), config.authWaitTimeout().toMillis());
      panel.bind(session.control(), System.currentTimeMillis(), () -> startRun(manifest));
      mainWindow.showRun(panel);
      session.start();
      LOG.info("Run {} started ({} entries)", runId, manifest.entries().size());

      Thread watcher =
          new Thread(
              () -> {
                try {
                  RunSummary summary = session.await(Long.MAX_VALUE);
                  if (summary != null) {
                    LOG.info(
                        "Run {} finished: {} (submitted {}, accepted {}, interrupted {})",
                        runId,
                        summary.outcome(),
                        summary.submitted(),
                        summary.accepted(),
                        summary.interrupted());
                  }
                  String text =
                      summary != null
                          ? describe(summary)
                          : "Run failed before finishing — see logs/leetmd.log";

                  java.nio.file.Path reportPath = null;
                  String reportText = null;
                  if (summary != null) {
                    try (SubmissionJournal forReport = openJournal()) {
                      reportPath =
                          com.leetmd.persist.ReportGenerator.write(
                              manifest, summary, config, forReport, dirs.reportDir());
                      reportText = java.nio.file.Files.readString(reportPath);
                    } catch (Exception e) {
                      LOG.warn("Report generation failed: {}", e.getMessage());
                    }
                  }
                  java.nio.file.Path rp = reportPath;
                  String rt = reportText;
                  AppWiring.onEdt(
                      () -> {
                        panel.markFinished(text);
                        if (rp != null) {
                          mainWindow.showReport(
                              new com.leetmd.ui.ReportView(
                                  rp, rt, dirs, com.leetmd.ui.FolderOpener.desktopBrowser()));
                        }
                      });
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              },
              "leetmd-run-watch");
      watcher.setDaemon(true);
      watcher.start();
    } catch (Exception e) {
      LOG.error("Could not start the run: {}", e.getMessage(), e);
      com.leetmd.ui.ErrorDialogs.show(
          mainWindow,
          "RUN_START_FAILED",
          String.valueOf(e.getMessage()),
          "Check the browser channel in Settings, then press Start again.");
    }
  }

  /** Settings → run limits (ADR-012 defaults preserved for anything settings don't own). */
  private RunConfig runConfigFromSettings() {
    RunConfig defaults = RunConfig.defaults();
    Settings.Submission sub = settings.submission;
    Settings.Retry retry = settings.retry;
    int backoff = Math.max(1, retry.backoffSeconds);
    return new RunConfig(
        sub.runBeforeSubmit,
        Settings.CONFIRM_EACH.equals(sub.confirmationMode)
            ? RunConfig.ConfirmationMode.PER_PROBLEM
            : RunConfig.ConfirmationMode.BATCH,
        sub.minDelaySeconds,
        defaults.jitterPercent(),
        sub.maxPerRun,
        sub.maxConsecutiveFailures,
        Math.max(1, retry.maxAttempts),
        java.util.List.of(backoff, backoff * 3),
        settings.verdictTimeoutSeconds,
        defaults.verdictPollMillis(),
        defaults.authWaitTimeoutSeconds(),
        settings.dedupeWindowDays);
  }

  /** Journal opened on whichever thread calls it (P7-2 single-writer: they append too). */
  private SubmissionJournal openJournal() {
    try {
      return SubmissionJournal.open(dirs);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static String newRunId() {
    return "r-"
        + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
            .withZone(ZoneId.systemDefault())
            .format(Instant.now());
  }

  private static String describe(RunSummary summary) {
    StringBuilder text = new StringBuilder(summary.outcome().name());
    text.append(" — submitted ").append(summary.submitted());
    text.append(", accepted ").append(summary.accepted());
    text.append(", skipped ").append(summary.skipped());
    text.append(", interrupted ").append(summary.interrupted());
    if (summary.message() != null && !summary.message().isBlank()) {
      text.append(" — ").append(summary.message());
    }
    return text.toString();
  }

  private void applyLookAndFeel() {
    try {
      FlatLightLaf.setup();
    } catch (Exception e) {
      LOG.warn("FlatLaf unavailable ({}), falling back to system look and feel", e.getMessage());
      try {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
      } catch (Exception ignored) {
        // Default LAF is acceptable.
      }
    }
  }

  /** Called on window close / JVM shutdown: persist settings, release resources. */
  public void shutdown() {
    if (settings != null) {
      try {
        settingsStore.save(settings);
        LOG.info("Settings saved on shutdown");
      } catch (Exception e) {
        LOG.warn("Could not save settings on shutdown: {}", e.getMessage());
      }
    }
  }

  public AppDirectories dirs() {
    return dirs;
  }

  public SettingsStore settingsStore() {
    return settingsStore;
  }

  public Settings settings() {
    return settings;
  }

  public void replaceSettings(Settings newSettings) {
    this.settings = newSettings.normalized();
  }

  public boolean settingsResetNoticed() {
    return settingsResetNoticed;
  }

  public MainWindow mainWindow() {
    return mainWindow;
  }

  /** Runs {@code runnable} on the Swing EDT (single helper so UI marshalling stays consistent). */
  public static void onEdt(Runnable runnable) {
    if (SwingUtilities.isEventDispatchThread()) {
      runnable.run();
    } else {
      SwingUtilities.invokeLater(runnable);
    }
  }
}
