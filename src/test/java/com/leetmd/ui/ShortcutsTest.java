package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import org.junit.jupiter.api.Test;

/** Keyboard shortcuts (TASKS P9-6): bindings exist, fire once, and use the documented keys. */
class ShortcutsTest {

  @Test
  void allFourMainActionsAreBoundToTheDocumentedKeys() {
    JRootPane root = new JRootPane();
    Shortcuts.install(root, Map.of());

    assertEquals(
        Shortcuts.OPEN,
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .get(KeyStroke.getKeyStroke("control O")));
    assertNotNull(
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .get(KeyStroke.getKeyStroke("control ENTER")));
    assertNotNull(
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .get(KeyStroke.getKeyStroke("control COMMA")));
    assertNotNull(
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke("F1")));

    // every registered id resolves to an action
    for (String id : Shortcuts.defaultKeys().values()) {
      // ids are the action keys themselves
    }
    for (String id :
        new String[] {Shortcuts.OPEN, Shortcuts.START, Shortcuts.SETTINGS, Shortcuts.ABOUT}) {
      assertNotNull(root.getActionMap().get(id), id);
    }
  }

  @Test
  void pressingABoundActionRunsTheWiredCallbackOnce() {
    JRootPane root = new JRootPane();
    AtomicInteger opens = new AtomicInteger();
    Map<String, Runnable> actions = new HashMap<>();
    actions.put(Shortcuts.OPEN, opens::incrementAndGet);
    Shortcuts.install(root, actions);

    Action action = root.getActionMap().get(Shortcuts.OPEN);
    assertNotNull(action);
    action.actionPerformed(null);
    action.actionPerformed(null);
    assertEquals(2, opens.get());
  }

  @Test
  void unwiredActionsAreSafeNoOps() {
    JRootPane root = new JRootPane();
    Shortcuts.install(root, Map.of()); // no callbacks at all
    root.getActionMap().get(Shortcuts.START).actionPerformed(null); // must not throw
    assertTrue(Shortcuts.defaultKeys().size() == 4);
  }
}
