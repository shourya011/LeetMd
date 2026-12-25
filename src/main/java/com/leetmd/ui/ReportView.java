package com.leetmd.ui;

import com.leetmd.persist.AppDirectories;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.nio.file.Path;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;

/**
 * Final report screen (TASKS P9-5): the generated markdown shown in-app, plus buttons to open the
 * report file / logs folder / data folder — all through {@link FolderOpener}, never an arbitrary
 * path.
 */
public final class ReportView extends JPanel {

  private final JTextArea area = new JTextArea();
  private final JButton openReportButton = new JButton("Open report file");
  private final JButton openLogsButton = new JButton("Open logs folder");
  private final JButton openDataButton = new JButton("Open data folder");
  private final Path reportFile;
  private final AppDirectories dirs;
  private final FolderOpener.Browser browser;
  private final JButton backButton = new JButton("Back");
  private Runnable onBack;

  public ReportView(
      Path reportFile, String reportText, AppDirectories dirs, FolderOpener.Browser browser) {
    super(new BorderLayout(8, 8));
    this.reportFile = reportFile;
    this.dirs = dirs;
    this.browser = browser;
    setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

    JLabel header =
        new JLabel("Run report — " + (reportFile == null ? "" : reportFile.getFileName()));
    header.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
    add(header, BorderLayout.NORTH);

    area.setEditable(false);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    area.setText(reportText == null ? "" : reportText);
    area.setCaretPosition(0);
    add(new JScrollPane(area), BorderLayout.CENTER);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    openReportButton.addActionListener(
        e -> act(() -> FolderOpener.openReport(dirs, reportFile, browser)));
    openLogsButton.addActionListener(e -> act(() -> FolderOpener.openLogs(dirs, browser)));
    openDataButton.addActionListener(e -> act(() -> FolderOpener.openData(dirs, browser)));
    openReportButton.setEnabled(reportFile != null);
    backButton.setVisible(false);
    backButton.addActionListener(
        e -> {
          if (onBack != null) {
            onBack.run();
          }
        });
    buttons.add(backButton);
    buttons.add(openReportButton);
    buttons.add(openLogsButton);
    buttons.add(openDataButton);
    add(buttons, BorderLayout.SOUTH);
  }

  private void act(ThrowingRunnable action) {
    try {
      action.run();
    } catch (Exception e) {
      if (!java.awt.GraphicsEnvironment.isHeadless()) {
        JOptionPane.showMessageDialog(
            this, e.getMessage(), "Could not open", JOptionPane.WARNING_MESSAGE);
      }
    }
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws Exception;
  }

  /** Wire the "Back to file pick" action (MainWindow); shows the button when non-null. */
  public void setOnBack(Runnable onBack) {
    this.onBack = onBack;
    backButton.setVisible(onBack != null);
  }

  // Test accessors (same package).
  String reportText() {
    return area.getText();
  }

  JButton openReportButton() {
    return openReportButton;
  }

  JButton openLogsButton() {
    return openLogsButton;
  }

  JButton openDataButton() {
    return openDataButton;
  }

  JButton backButton() {
    return backButton;
  }
}
