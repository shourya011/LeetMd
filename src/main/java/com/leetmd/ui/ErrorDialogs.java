package com.leetmd.ui;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import javax.swing.JOptionPane;

/**
 * The one error-dialog pattern (TASKS P9-6): <b>code + message + next action</b>, every time.
 * {@link #format} is pure (tested headless); {@link #show} is a thin guarded wrapper so no code
 * path invents its own wording.
 */
public final class ErrorDialogs {

  private ErrorDialogs() {}

  /**
   * Canonical layout: {@code CODE — message} then {@code → action} on its own line.
   *
   * @param code short stable code (e.g. {@code E_MISSING_CODE}, {@code W_...}, or a run outcome)
   * @param action what the user should do next; blank/null omits the line
   */
  public static String format(String code, String message, String action) {
    StringBuilder text = new StringBuilder();
    text.append(code == null || code.isBlank() ? "ERROR" : code.trim());
    text.append(" — ").append(message == null ? "" : message.trim());
    if (action != null && !action.isBlank()) {
      text.append("\n→ ").append(action.trim());
    }
    return text.toString();
  }

  /** Shows the standard dialog; no-op when no display is available (headless tests). */
  public static void show(Component parent, String code, String message, String action) {
    if (GraphicsEnvironment.isHeadless()) {
      return;
    }
    JOptionPane.showMessageDialog(
        parent, format(code, message, action), "LeetMd", JOptionPane.ERROR_MESSAGE);
  }

  /** Same pattern as {@link #show} but for warnings (risky settings, recoverable issues). */
  public static void showWarning(Component parent, String code, String message, String action) {
    if (GraphicsEnvironment.isHeadless()) {
      return;
    }
    JOptionPane.showMessageDialog(
        parent, format(code, message, action), "LeetMd", JOptionPane.WARNING_MESSAGE);
  }
}
