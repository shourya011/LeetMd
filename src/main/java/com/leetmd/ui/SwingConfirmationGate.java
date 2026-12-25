package com.leetmd.ui;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.run.ConfirmationGate;
import java.util.Objects;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Confirmation gates as blocking dialogs (TASKS P9-2, FR-12 / ADR-012). The orchestrator calls
 * these on the run thread; we marshal to the EDT, show the dialog, and hand the answer back. The
 * prompt is injectable so tests drive decisions without a display, and any failure to show the
 * dialog fails <em>closed</em> (denied) — never a silent approval.
 */
public final class SwingConfirmationGate implements ConfirmationGate {

  /** Blocking answer to a confirmation question. */
  @FunctionalInterface
  public interface Prompt {
    boolean approved(String message);
  }

  private final Prompt prompt;

  public SwingConfirmationGate(Prompt prompt) {
    this.prompt = Objects.requireNonNull(prompt);
  }

  /** Production gate: modal OK/Cancel dialog on the EDT. */
  public SwingConfirmationGate() {
    this(SwingConfirmationGate::showDialog);
  }

  @Override
  public void confirmBatch(Manifest manifest) throws GateDeniedException {
    String message =
        "Submit "
            + manifest.okCount()
            + " problem(s) from "
            + manifest.sourceFile()
            + " now? Rate limits and confirmation rules apply.";
    if (!prompt.approved(message)) {
      throw new GateDeniedException("Batch confirmation declined");
    }
  }

  @Override
  public void confirmProblem(ProblemEntry entry) throws GateDeniedException {
    String message = "Submit \"" + entry.title() + "\" (" + entry.slug() + ") now?";
    if (!prompt.approved(message)) {
      throw new GateDeniedException("Confirmation declined for " + entry.slug());
    }
  }

  private static boolean showDialog(String message) {
    try {
      final boolean[] approved = {false};
      SwingUtilities.invokeAndWait(
          () ->
              approved[0] =
                  JOptionPane.showConfirmDialog(
                          null,
                          message,
                          "Confirm submission",
                          JOptionPane.OK_CANCEL_OPTION,
                          JOptionPane.QUESTION_MESSAGE)
                      == JOptionPane.OK_OPTION);
      return approved[0];
    } catch (Exception e) {
      return false; // fail closed — no dialog, no submission
    }
  }
}
