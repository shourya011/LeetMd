package com.leetmd.ui;

import com.leetmd.core.model.Settings;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * Settings editor (TASKS P9-3): submission/retry/browser/logging values with validation messages, a
 * defaults reset, and an explicit "I understand" acknowledgement for risky values. Decisions and
 * validation live in {@link SettingsFormModel}; this class only collects strings and reports
 * results back through {@code onSave}.
 */
public final class SettingsDialog extends JDialog {

  private final SettingsFormModel model = new SettingsFormModel();

  private final JComboBox<String> channel =
      new JComboBox<>(new String[] {"chrome", "msedge", "chromium"});
  private final JCheckBox headless = new JCheckBox("Headless (no visible browser window)");
  private final JCheckBox runBeforeSubmit =
      new JCheckBox("Run the code before submitting (compile gate)");
  private final JComboBox<String> confirmation = new JComboBox<>(new String[] {"batch", "each"});
  private final JTextField delay = new JTextField(6);
  private final JTextField maxPerRun = new JTextField(6);
  private final JTextField maxFailures = new JTextField(6);
  private final JTextField retryAttempts = new JTextField(6);
  private final JTextField retryBackoff = new JTextField(6);
  private final JTextField verdictTimeout = new JTextField(6);
  private final JTextField dedupeDays = new JTextField(6);
  private final JComboBox<String> logLevel =
      new JComboBox<>(new String[] {"DEBUG", "INFO", "WARN", "ERROR"});
  private final JCheckBox acknowledge = new JCheckBox("I understand the risks of these values");
  private final JLabel hint = new JLabel(" ");

  private final Consumer<Settings> onSave;

  public SettingsDialog(Component parent, Settings current, Consumer<Settings> onSave) {
    super((java.awt.Window) parent, "Settings", java.awt.Dialog.ModalityType.APPLICATION_MODAL);
    this.onSave = onSave;
    model.loadFrom(current);
    buildForm();
    syncFormFromModel();
    pack();
    setLocationRelativeTo(parent);
  }

  private void buildForm() {
    JPanel form = new JPanel(new GridBagLayout());
    form.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
    GridBagConstraints c = new GridBagConstraints();
    c.insets = new Insets(3, 4, 3, 4);
    c.anchor = GridBagConstraints.WEST;
    c.fill = GridBagConstraints.HORIZONTAL;
    c.weightx = 1;

    int row = 0;
    row = addRow(form, c, row, "Browser channel:", channel);
    row = addRow(form, c, row, "", headless);
    row = addRow(form, c, row, "Confirmation:", confirmation);
    row = addRow(form, c, row, "Delay between problems (s):", delay);
    row = addRow(form, c, row, "Problems per run:", maxPerRun);
    row = addRow(form, c, row, "Stop after consecutive failures:", maxFailures);
    row = addRow(form, c, row, "Retry attempts:", retryAttempts);
    row = addRow(form, c, row, "Retry backoff (s):", retryBackoff);
    row = addRow(form, c, row, "Verdict timeout (s):", verdictTimeout);
    row = addRow(form, c, row, "Dedupe window (days):", dedupeDays);
    row = addRow(form, c, row, "Log level:", logLevel);
    row = addRow(form, c, row, "", runBeforeSubmit);

    c.gridx = 0;
    c.gridy = row++;
    c.gridwidth = 2;
    hint.setForeground(new java.awt.Color(180, 90, 0));
    form.add(hint, c);

    c.gridy = row++;
    acknowledge.setVisible(false);
    form.add(acknowledge, c);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
    JButton reset = new JButton("Reset to defaults");
    reset.addActionListener(
        e -> {
          model.resetToDefaults();
          syncFormFromModel();
        });
    JButton cancel = new JButton("Cancel");
    cancel.addActionListener(e -> dispose());
    JButton save = new JButton("Save");
    save.addActionListener(e -> save());
    buttons.add(reset);
    buttons.add(cancel);
    buttons.add(save);

    // live risky-hint: any edit re-evaluates the acknowledgement requirement
    java.awt.event.ActionListener live = e -> refreshHint();
    channel.addActionListener(live);
    confirmation.addActionListener(live);
    logLevel.addActionListener(live);
    for (JTextField field :
        new JTextField[] {
          delay, maxPerRun, maxFailures, retryAttempts, retryBackoff, verdictTimeout, dedupeDays
        }) {
      field
          .getDocument()
          .addDocumentListener(
              new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                  refreshHint();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                  refreshHint();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                  refreshHint();
                }
              });
    }

    getContentPane().setLayout(new BorderLayout());
    getContentPane().add(form, BorderLayout.CENTER);
    getContentPane().add(buttons, BorderLayout.SOUTH);
    refreshHint();
  }

  private int addRow(JPanel form, GridBagConstraints c, int row, String label, Component field) {
    c.gridwidth = 1;
    c.gridx = 0;
    c.gridy = row;
    c.weightx = 0;
    form.add(new JLabel(label), c);
    c.gridx = 1;
    c.weightx = 1;
    form.add(field, c);
    return row + 1;
  }

  private void syncFormFromModel() {
    channel.setSelectedItem(model.browserChannel);
    headless.setSelected(model.browserHeadless);
    confirmation.setSelectedItem(model.confirmationMode);
    delay.setText(model.minDelaySeconds);
    maxPerRun.setText(model.maxPerRun);
    maxFailures.setText(model.maxConsecutiveFailures);
    retryAttempts.setText(model.retryMaxAttempts);
    retryBackoff.setText(model.retryBackoffSeconds);
    verdictTimeout.setText(model.verdictTimeoutSeconds);
    dedupeDays.setText(model.dedupeWindowDays);
    logLevel.setSelectedItem(model.logLevel);
    runBeforeSubmit.setSelected(model.runBeforeSubmit);
    refreshHint();
  }

  private void pullFormIntoModel() {
    model.browserChannel = String.valueOf(channel.getSelectedItem());
    model.browserHeadless = headless.isSelected();
    model.confirmationMode = String.valueOf(confirmation.getSelectedItem());
    model.minDelaySeconds = delay.getText();
    model.maxPerRun = maxPerRun.getText();
    model.maxConsecutiveFailures = maxFailures.getText();
    model.retryMaxAttempts = retryAttempts.getText();
    model.retryBackoffSeconds = retryBackoff.getText();
    model.verdictTimeoutSeconds = verdictTimeout.getText();
    model.dedupeWindowDays = dedupeDays.getText();
    model.logLevel = String.valueOf(logLevel.getSelectedItem());
    model.runBeforeSubmit = runBeforeSubmit.isSelected();
  }

  private void refreshHint() {
    pullFormIntoModel();
    String text = model.acknowledgementHint();
    hint.setText(text);
    acknowledge.setVisible(!text.isEmpty());
    if (text.isEmpty()) {
      acknowledge.setSelected(false);
    }
  }

  private void save() {
    pullFormIntoModel();
    List<String> errors = model.validate();
    if (!errors.isEmpty()) {
      JOptionPane.showMessageDialog(
          this, String.join("\n", errors), "Invalid settings", JOptionPane.WARNING_MESSAGE);
      return;
    }
    Settings built;
    try {
      built = model.toSettings(acknowledge.isSelected());
    } catch (IllegalStateException e) {
      JOptionPane.showMessageDialog(
          this, e.getMessage(), "Confirm risky values", JOptionPane.WARNING_MESSAGE);
      return;
    }
    try {
      onSave.accept(built);
      dispose();
    } catch (RuntimeException e) {
      JOptionPane.showMessageDialog(
          this,
          "Could not save settings:\n" + e.getMessage(),
          "Save failed",
          JOptionPane.ERROR_MESSAGE);
    }
  }
}
