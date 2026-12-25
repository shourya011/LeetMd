package com.leetmd.ui;

import com.leetmd.run.RunControl;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.Timer;

/**
 * Run screen (TASKS P9-2): per-problem progress table, elapsed time, current step, and the
 * Pause/Resume/Cancel/Retry controls. Buttons call straight into {@link RunControl} (the same
 * object the orchestrator polls), so what you click is what the run does. A 500 ms Swing timer
 * repaints on the EDT — the orchestrator thread never touches Swing.
 */
public final class RunPanel extends JPanel {

  private final RunProgressModel model;
  private final JTable table;
  private final JLabel authLabel = new JLabel(" ");
  private final JLabel stepLabel = new JLabel(" ");
  private final JLabel outcomeLabel = new JLabel(" ");
  private final JLabel elapsedLabel = new JLabel("Elapsed: 0:00");
  private final JButton pauseButton = new JButton("Pause");
  private final JButton resumeButton = new JButton("Resume");
  private final JButton cancelButton = new JButton("Cancel");
  private final JButton retryButton = new JButton("Retry");

  private final Timer ticker;

  private RunControl control;
  private long startedAtMillis;
  private Runnable retryAction;
  private boolean finished;
  private final long authWaitMillis;
  private boolean challengeDialogShown;

  /** Six-minute default auth wait; production passes {@code config.authWaitTimeout()}. */
  public RunPanel(RunProgressModel model) {
    this(model, 600_000L);
  }

  public RunPanel(RunProgressModel model, long authWaitMillis) {
    super(new BorderLayout(8, 8));
    this.model = Objects.requireNonNull(model);
    this.authWaitMillis = authWaitMillis;
    this.table = new JTable(model);
    setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

    JPanel north = new JPanel(new BorderLayout());
    authLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
    authLabel.setForeground(new java.awt.Color(20, 90, 160));
    north.add(authLabel, BorderLayout.NORTH);
    stepLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
    north.add(stepLabel, BorderLayout.CENTER);
    north.add(outcomeLabel, BorderLayout.SOUTH);
    add(north, BorderLayout.NORTH);

    table.setFillsViewportHeight(true);
    table.getColumnModel().getColumn(0).setPreferredWidth(40);
    table.getColumnModel().getColumn(1).setPreferredWidth(180);
    table.getColumnModel().getColumn(2).setPreferredWidth(170);
    table.getColumnModel().getColumn(3).setPreferredWidth(150);
    table.getColumnModel().getColumn(4).setPreferredWidth(320);
    add(new JScrollPane(table), BorderLayout.CENTER);

    JPanel south = new JPanel(new BorderLayout());
    south.add(elapsedLabel, BorderLayout.WEST);
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    pauseButton.addActionListener(e -> onPause());
    resumeButton.addActionListener(e -> onResume());
    cancelButton.addActionListener(e -> onCancel());
    retryButton.addActionListener(e -> onRetry());
    retryButton.setVisible(false);
    buttons.add(pauseButton);
    buttons.add(resumeButton);
    buttons.add(cancelButton);
    buttons.add(retryButton);
    south.add(buttons, BorderLayout.EAST);
    add(south, BorderLayout.SOUTH);

    ticker = new Timer(500, e -> refresh());
    ticker.start();
    refresh();
  }

  /** Wires the controls to a live run. Called once per session, on the EDT. */
  public void bind(RunControl control, long startedAtMillis, Runnable retryAction) {
    this.control = Objects.requireNonNull(control);
    this.startedAtMillis = startedAtMillis;
    this.retryAction = retryAction;
    this.finished = false;
    this.challengeDialogShown = false;
    this.outcomeLabel.setText(" ");
    refresh();
  }

  /** Flips the panel into its finished state: controls lock, Retry appears. */
  public void markFinished(String outcomeText) {
    finished = true;
    outcomeLabel.setText(outcomeText);
    ticker.stop();
    refresh();
  }

  // Package-private so tests can drive them without relying on JButton's press timer.
  void onPause() {
    if (control != null && !finished) {
      control.pause();
      refresh();
    }
  }

  void onResume() {
    if (control != null && !finished) {
      control.resume();
      refresh();
    }
  }

  void onCancel() {
    if (control != null && !finished) {
      control.cancel();
      refresh();
    }
  }

  void onRetry() {
    if (finished && retryAction != null) {
      retryAction.run();
    }
  }

  private void refresh() {
    model.fireTableDataChanged();
    stepLabel.setText(model.currentStep());
    refreshAuthBanner();
    if (control != null) {
      elapsedLabel.setText(
          "Elapsed: " + formatElapsed(System.currentTimeMillis() - startedAtMillis));
    }
    boolean live = control != null && !finished;
    pauseButton.setEnabled(live && !control.isPaused() && !control.isCancelled());
    resumeButton.setEnabled(live && control.isPaused() && !control.isCancelled());
    cancelButton.setEnabled(live && !control.isCancelled());
    retryButton.setVisible(finished);
    retryButton.setEnabled(finished && retryAction != null);
  }

  /** Auth banner + one-time challenge dialog (P9-4). Runs on the EDT (ticker or button). */
  private void refreshAuthBanner() {
    RunProgressModel.AuthPhase phase = model.authPhase();
    long now = System.currentTimeMillis();
    switch (phase) {
      case NONE -> authLabel.setText(" ");
      case WAITING -> {
        long remaining = authWaitMillis - (now - model.authSinceMillis());
        authLabel.setText(
            remaining > 0
                ? AuthMessaging.loginWaitBanner(remaining)
                : AuthMessaging.timeoutNextSteps((int) (authWaitMillis / 1000)));
      }
      case CHALLENGE -> {
        authLabel.setText(AuthMessaging.challengeBanner());
        if (!challengeDialogShown && !java.awt.GraphicsEnvironment.isHeadless()) {
          challengeDialogShown = true;
          javax.swing.JOptionPane.showMessageDialog(
              this,
              AuthMessaging.challengeInstructions(),
              "Security challenge detected",
              javax.swing.JOptionPane.WARNING_MESSAGE);
        }
      }
      case SIGNED_IN -> authLabel.setText("Signed in — continuing");
    }
  }

  /** {@code 0:00}, {@code 1:05}, or {@code 1:02:03} past an hour. */
  static String formatElapsed(long millis) {
    long totalSeconds = Math.max(0, millis) / 1000;
    long hours = totalSeconds / 3600;
    long minutes = (totalSeconds % 3600) / 60;
    long seconds = totalSeconds % 60;
    return hours > 0
        ? String.format("%d:%02d:%02d", hours, minutes, seconds)
        : String.format("%d:%02d", minutes, seconds);
  }

  // Test accessors (same package).
  JButton pauseButton() {
    return pauseButton;
  }

  JButton resumeButton() {
    return resumeButton;
  }

  JButton cancelButton() {
    return cancelButton;
  }

  JButton retryButton() {
    return retryButton;
  }

  String outcomeText() {
    return outcomeLabel.getText();
  }

  String authBannerText() {
    return authLabel.getText();
  }

  /** Test seam: run one refresh cycle on the calling thread. */
  void refreshForTests() {
    refresh();
  }

  Dimension preferredSizeForTests() {
    return getPreferredSize();
  }
}
