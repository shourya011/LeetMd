package com.leetmd.ui;

import java.awt.event.ActionEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

/**
 * Keyboard shortcuts for the main actions (TASKS P9-6). Registered against a root pane so the
 * bindings are inspectable (and unit-testable) without showing a window.
 *
 * <ul>
 *   <li>Ctrl+O — open a Markdown file
 *   <li>Ctrl+Enter — start the run (when enabled)
 *   <li>Ctrl+, — settings
 *   <li>F1 — about box
 * </ul>
 */
public final class Shortcuts {

  public static final String OPEN = "leetmd.open";
  public static final String START = "leetmd.start";
  public static final String SETTINGS = "leetmd.settings";
  public static final String ABOUT = "leetmd.about";

  private Shortcuts() {}

  /** Installs every binding; actions are no-ops until wired (tests inspect the maps). */
  public static void install(JComponent rootPane, Map<String, Runnable> actions) {
    Map<String, String> keys = defaultKeys();
    for (Map.Entry<String, String> binding : keys.entrySet()) {
      String actionId = binding.getKey();
      String keystroke = binding.getValue();
      Runnable action = actions.get(actionId);
      rootPane
          .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
          .put(KeyStroke.getKeyStroke(keystroke), actionId);
      rootPane
          .getActionMap()
          .put(
              actionId,
              new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                  if (action != null) {
                    action.run();
                  }
                }
              });
    }
  }

  /** action id → keystroke string (single source of truth for docs + About box). */
  public static Map<String, String> defaultKeys() {
    Map<String, String> keys = new LinkedHashMap<>();
    keys.put(OPEN, "control O");
    keys.put(START, "control ENTER");
    keys.put(SETTINGS, "control COMMA");
    keys.put(ABOUT, "F1");
    return keys;
  }
}
