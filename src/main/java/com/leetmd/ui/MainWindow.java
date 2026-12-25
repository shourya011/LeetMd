package com.leetmd.ui;

import com.leetmd.app.AppInfo;
import com.leetmd.app.AppWiring;
import com.leetmd.core.model.Manifest;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.nio.file.Path;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Main application window: the file pick → preview → start workflow (TASKS P9-1). Thin UI — all
 * parsing/validation lives in {@link LoadPreview}, the grid in {@link PreviewTableModel}; this
 * class only arranges components and forwards user intent. Run controls arrive with P9-2 behind the
 * same {@link #setStartHandler} seam.
 */
public final class MainWindow extends JFrame {

  private final AppWiring wiring;

  private static final String CARD_PICK = "pick";
  private static final String CARD_PREVIEW = "preview";
  private static final String CARD_RUN = "run";
  private static final String CARD_REPORT = "report";

  private final CardLayout cards = new CardLayout();
  private final JPanel workflow = new JPanel(cards);

  private final PreviewTableModel tableModel = new PreviewTableModel();
  private final JTable table = new JTable(tableModel);
  private final JList<String> errorList = new JList<>();

  private final JLabel fileLabel = new JLabel("No file chosen yet");
  private final JLabel summaryLabel = new JLabel(" ");
  private final JLabel emptyHint =
      new JLabel(
          "<html>No runnable problems in this file yet —<br>"
              + "check the Problems list below for what to fix.");
  private final JButton startButton = new JButton("Start run…");

  private LoadPreview.Result current;
  private Consumer<Manifest> startHandler;
  private RunPanel runPanel;
  private ReportView reportView;

  public MainWindow(AppWiring wiring) {
    super(AppInfo.displayName());
    this.wiring = wiring;
    setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
    setMinimumSize(new Dimension(860, 560));
    setSize(1000, 680);
    setLocationRelativeTo(null);

    JPanel root = new JPanel(new BorderLayout());

    JLabel header = new JLabel(AppInfo.NAME, SwingConstants.CENTER);
    header.setFont(header.getFont().deriveFont(Font.BOLD, 22f));
    header.setBorder(BorderFactory.createEmptyBorder(14, 12, 6, 12));
    root.add(header, BorderLayout.NORTH);

    workflow.add(buildPickCard(), CARD_PICK);
    workflow.add(buildPreviewCard(), CARD_PREVIEW);
    root.add(workflow, BorderLayout.CENTER);

    JLabel status = new JLabel("Data directory: " + wiring.dirs().dataDir());
    status.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
    root.add(status, BorderLayout.SOUTH);

    setContentPane(root);
    installShortcuts();
    cards.show(workflow, CARD_PICK);
  }

  private void installShortcuts() {
    java.util.Map<String, Runnable> actions = new java.util.HashMap<>();
    actions.put(Shortcuts.OPEN, this::chooseFile);
    actions.put(
        Shortcuts.START,
        () -> {
          if (startButton.isEnabled()) {
            startRequested();
          }
        });
    actions.put(Shortcuts.SETTINGS, () -> wiring.openSettings(MainWindow.this));
    actions.put(Shortcuts.ABOUT, this::showAbout);
    Shortcuts.install(getRootPane(), actions);
  }

  private void showAbout() {
    com.leetmd.persist.AppDirectories dirs = wiring.dirs();
    javax.swing.JOptionPane.showMessageDialog(
        this,
        AboutBox.text(
            AppInfo.NAME, AppInfo.version(), dirs.dataDir(), dirs.logDir(), dirs.reportDir()),
        "About " + AppInfo.NAME,
        javax.swing.JOptionPane.INFORMATION_MESSAGE);
  }

  private JPanel buildPickCard() {
    JPanel pick = new JPanel();
    pick.setLayout(new BoxLayout(pick, BoxLayout.Y_AXIS));

    JLabel welcome =
        new JLabel(
            "<html><div style='text-align:center'>"
                + "Import a Markdown file of LeetCode solutions, review the plan,<br>"
                + "then run submissions in your own browser session.<br><br>"
                + "When a run starts, the browser opens for <b>you</b> to sign in —<br>"
                + "the app waits with a countdown and never handles your password.<br><br>"
                + "Your credentials stay on LeetCode — this app never sees your password."
                + "</div></html>",
            SwingConstants.CENTER);
    welcome.setAlignmentX(CENTER_ALIGNMENT);
    welcome.setBorder(BorderFactory.createEmptyBorder(24, 24, 12, 24));
    pick.add(welcome);

    JButton choose = new JButton("Choose Markdown file…");
    choose.setAlignmentX(CENTER_ALIGNMENT);
    choose.addActionListener(e -> chooseFile());
    pick.add(choose);

    JButton settings = new JButton("Settings…");
    settings.setAlignmentX(CENTER_ALIGNMENT);
    settings.addActionListener(e -> wiring.openSettings(MainWindow.this));
    pick.add(settings);

    JButton about = new JButton("About…");
    about.setAlignmentX(CENTER_ALIGNMENT);
    about.addActionListener(e -> showAbout());
    pick.add(about);

    pick.add(Box.createVerticalStrut(12));
    fileLabel.setAlignmentX(CENTER_ALIGNMENT);
    fileLabel.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
    pick.add(fileLabel);

    pick.add(Box.createVerticalGlue());
    return pick;
  }

  private JPanel buildPreviewCard() {
    JPanel preview = new JPanel(new BorderLayout(8, 8));
    preview.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

    JPanel north = new JPanel(new BorderLayout());
    north.add(summaryLabel, BorderLayout.NORTH);
    north.add(fileLabel, BorderLayout.SOUTH);
    emptyHint.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
    emptyHint.setVisible(false);
    north.add(emptyHint, BorderLayout.CENTER);
    preview.add(north, BorderLayout.NORTH);

    table.setFillsViewportHeight(true);
    table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
    table.getColumnModel().getColumn(0).setPreferredWidth(40);
    table.getColumnModel().getColumn(1).setPreferredWidth(220);
    table.getColumnModel().getColumn(2).setPreferredWidth(170);
    table.getColumnModel().getColumn(3).setPreferredWidth(90);
    table.getColumnModel().getColumn(4).setPreferredWidth(140);
    table.getColumnModel().getColumn(5).setPreferredWidth(150);
    table.getColumnModel().getColumn(6).setPreferredWidth(280);
    preview.add(new JScrollPane(table), BorderLayout.CENTER);

    JPanel south = new JPanel(new BorderLayout(8, 8));
    JLabel errorsHeader = new JLabel("Problems (fix before these can run):");
    errorsHeader.setBorder(BorderFactory.createEmptyBorder(4, 0, 2, 0));
    south.add(errorsHeader, BorderLayout.NORTH);

    errorList.setVisibleRowCount(4);
    JScrollPane errorScroll = new JScrollPane(errorList);
    errorScroll.setPreferredSize(new Dimension(100, 96));
    south.add(errorScroll, BorderLayout.CENTER);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    JButton back = new JButton("Back");
    back.addActionListener(e -> cards.show(workflow, CARD_PICK));
    startButton.setEnabled(false);
    startButton.addActionListener(e -> startRequested());
    buttons.add(back);
    buttons.add(startButton);
    south.add(buttons, BorderLayout.SOUTH);

    preview.add(south, BorderLayout.SOUTH);
    return preview;
  }

  private void chooseFile() {
    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle("Choose a Markdown file of LeetCode solutions");
    chooser.setFileFilter(new FileNameExtensionFilter("Markdown files (*.md)", "md"));
    int result = chooser.showOpenDialog(this);
    if (result == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
      showFile(chooser.getSelectedFile().toPath());
    }
  }

  /**
   * Loads a file into the preview card (public so walkthroughs, tests and the screenshot harness
   * can drive the workflow without the file chooser). Handles empty/invalid files gracefully: the
   * table simply shows what exists, errors are listed, Start stays disabled.
   */
  public void showFile(Path mdFile) {
    current = LoadPreview.load(mdFile);
    tableModel.setRows(current.rows());
    emptyHint.setVisible(current.rows().isEmpty());
    errorList.setListData(current.errors().toArray(String[]::new));
    fileLabel.setText(mdFile.toString());
    summaryLabel.setText(current.summary());
    refreshStartState();
    cards.show(workflow, CARD_PREVIEW);
  }

  private void startRequested() {
    if (current != null && current.canStart() && startHandler != null) {
      startHandler.accept(current.manifest());
    }
  }

  /** Called by the composition root once run controls exist (P9-2). */
  public void setStartHandler(Consumer<Manifest> handler) {
    this.startHandler = handler;
    refreshStartState();
  }

  /** Swaps to the final report screen (P9-5); Back returns to file pick. */
  public void showReport(ReportView view) {
    if (reportView != null) {
      workflow.remove(reportView);
    }
    reportView = view;
    view.setOnBack(() -> cards.show(workflow, CARD_PICK));
    workflow.add(view, CARD_REPORT);
    cards.show(workflow, CARD_REPORT);
  }

  /** Swaps the workflow to the run screen (P9-2). Only one run panel is shown at a time. */
  public void showRun(RunPanel panel) {
    if (runPanel != null) {
      workflow.remove(runPanel);
    }
    runPanel = panel;
    workflow.add(panel, CARD_RUN);
    cards.show(workflow, CARD_RUN);
  }

  private void refreshStartState() {
    boolean enabled = current != null && current.canStart() && startHandler != null;
    startButton.setEnabled(enabled);
    startButton.setToolTipText(
        startHandler == null
            ? "Run controls are not wired yet"
            : (current != null && !current.canStart()
                ? "At least one valid entry is required"
                : null));
  }

  /** Test/screenshot accessors (headful harness only). */
  public boolean isStartEnabled() {
    return startButton.isEnabled();
  }

  public LoadPreview.Result currentResult() {
    return current;
  }

  public PreviewTableModel tableModel() {
    return tableModel;
  }
}
