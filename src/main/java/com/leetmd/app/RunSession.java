package com.leetmd.app;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.RunConfig;
import com.leetmd.persist.SubmissionJournal;
import com.leetmd.run.ConfirmationGate;
import com.leetmd.run.EventRecorder;
import com.leetmd.run.RunControl;
import com.leetmd.run.RunEvent;
import com.leetmd.run.RunListener;
import com.leetmd.run.RunOrchestrator;
import com.leetmd.run.RunSummary;
import com.leetmd.run.SubmissionDriver;
import com.leetmd.ui.RunProgressModel;
import java.util.Objects;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One run's lifecycle (TASKS P9-2): owns the {@link RunControl}, the progress model the panel
 * renders, and the worker thread driving a real {@link RunOrchestrator}.
 *
 * <p>The journal is opened <em>on the worker thread</em> and closed when the run ends — the
 * single-writer rule (P7-2) means the thread that opens the journal is the only thread that may
 * append, and every orchestrator run writes from its own worker.
 */
public final class RunSession {

  private static final Logger LOG = LoggerFactory.getLogger(RunSession.class);

  private final RunControl control = new RunControl();
  private final EventRecorder recorder = new EventRecorder();
  private final RunProgressModel progress = new RunProgressModel();

  private final Manifest manifest;
  private final RunConfig config;
  private final Supplier<SubmissionJournal> journalOpener;
  private final SubmissionDriver driver;
  private final ConfirmationGate gate;
  private final String runId;
  private final String sourceFile;
  private final RunListener extraListener;

  private Thread worker;
  private volatile RunSummary summary;

  public RunSession(
      Manifest manifest,
      RunConfig config,
      Supplier<SubmissionJournal> journalOpener,
      SubmissionDriver driver,
      ConfirmationGate gate,
      String runId,
      String sourceFile,
      RunListener extraListener) {
    this.manifest = Objects.requireNonNull(manifest);
    this.config = Objects.requireNonNull(config);
    this.journalOpener = Objects.requireNonNull(journalOpener);
    this.driver = Objects.requireNonNull(driver);
    this.gate = Objects.requireNonNull(gate);
    this.runId = Objects.requireNonNull(runId);
    this.sourceFile = Objects.requireNonNull(sourceFile);
    this.extraListener = extraListener;
  }

  /** Starts the run on a daemon worker thread. Idempotent-guarded. */
  public synchronized void start() {
    if (worker != null) {
      throw new IllegalStateException("run already started");
    }
    worker = new Thread(this::runWorker, "leetmd-run-" + runId);
    worker.setDaemon(true);
    worker.start();
  }

  private void runWorker() {
    SubmissionJournal journal = null;
    try {
      journal = journalOpener.get(); // single-writer: opened by (and only written by) this thread
      RunListener fan =
          event -> {
            recorder.onEvent(event);
            progress.onEvent(event);
            if (extraListener != null) {
              extraListener.onEvent(event);
            }
          };
      RunOrchestrator orchestrator =
          new RunOrchestrator(
              manifest, config, journal, driver, gate, control, fan, runId, sourceFile);
      summary = orchestrator.run();
    } catch (Exception e) {
      LOG.error("Run {} failed before completion: {}", runId, e.getMessage(), e);
      RunEvent failure = RunEvent.of(RunEvent.Type.WARNING, "Run failed: " + e.getMessage());
      recorder.onEvent(failure);
      progress.onEvent(failure);
    } finally {
      if (journal != null) {
        try {
          journal.close();
        } catch (Exception e) {
          LOG.warn("Could not close the journal: {}", e.getMessage());
        }
      }
      try {
        driver.close();
      } catch (Exception e) {
        // closing a broken browser must not mask the run outcome
      }
    }
  }

  /**
   * Blocks until the worker has fully finished (including journal/driver cleanup); returns the
   * summary, or null if still running at the timeout or the run failed before producing one.
   */
  public RunSummary await(long timeoutMillis) throws InterruptedException {
    Thread w;
    synchronized (this) {
      w = worker;
    }
    if (w == null) {
      return null;
    }
    w.join(timeoutMillis);
    if (summary != null && w.isAlive()) {
      w.join(5_000); // summary is set before cleanup — wait for the journal to close
    }
    return summary;
  }

  public RunControl control() {
    return control;
  }

  public RunProgressModel progress() {
    return progress;
  }

  public EventRecorder recorder() {
    return recorder;
  }

  public RunSummary summary() {
    return summary;
  }

  public String runId() {
    return runId;
  }

  public boolean isFinished() {
    Thread w;
    synchronized (this) {
      w = worker;
    }
    return w != null && !w.isAlive();
  }
}
