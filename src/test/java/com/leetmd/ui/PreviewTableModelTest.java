package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.PreviewRow;
import java.util.List;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import org.junit.jupiter.api.Test;

/** Preview grid model (TASKS P9-1): columns, cell mapping, change notification. Headless-safe. */
class PreviewTableModelTest {

  private static PreviewRow row(int index, String title, String slug) {
    return new PreviewRow(
        index, title, slug, "from URL", "Java", 42, "deadbeef", "Ready", true, List.of());
  }

  @Test
  void columnsMatchThePreviewContract() {
    PreviewTableModel model = new PreviewTableModel();
    assertEquals(
        List.of("#", "Title", "Slug", "Language", "Code", "Status", "Diagnostics"),
        java.util.Arrays.stream(columnNames(model)).toList());
  }

  private static String[] columnNames(PreviewTableModel model) {
    String[] names = new String[model.getColumnCount()];
    for (int i = 0; i < names.length; i++) {
      names[i] = model.getColumnName(i);
    }
    return names;
  }

  @Test
  void cellsMapFromPreviewRows() {
    PreviewTableModel model = new PreviewTableModel();
    model.setRows(List.of(row(0, "Two Sum", "two-sum")));
    assertEquals(1, model.getRowCount());
    assertEquals(1, model.getValueAt(0, 0));
    assertEquals("Two Sum", model.getValueAt(0, 1));
    assertEquals("two-sum", model.getValueAt(0, 2));
    assertEquals("Java", model.getValueAt(0, 3));
    assertEquals("42 ch · deadbeef", model.getValueAt(0, 4));
    assertEquals("Ready", model.getValueAt(0, 5));
    assertEquals("", model.getValueAt(0, 6));
    assertEquals("two-sum", model.rowAt(0).slug());
  }

  @Test
  void setRowsNotifiesListeners() {
    PreviewTableModel model = new PreviewTableModel();
    int[] events = {0};
    TableModelListener listener = (TableModelEvent e) -> events[0]++;
    model.addTableModelListener(listener);
    model.setRows(List.of(row(0, "A", "a")));
    assertEquals(1, events[0]);
    model.setRows(List.of());
    assertEquals(2, events[0]);
    assertEquals(0, model.getRowCount());
    assertTrue(events[0] >= 2);
  }
}
