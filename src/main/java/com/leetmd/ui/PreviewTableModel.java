package com.leetmd.ui;

import com.leetmd.core.model.PreviewRow;
import java.util.List;
import javax.swing.table.AbstractTableModel;

/**
 * Table model for the preview grid (TASKS P9-1). Swing's table model interface only — no frame or
 * component is ever constructed here, so the model is fully testable in a headless JVM.
 */
public final class PreviewTableModel extends AbstractTableModel {

  private static final String[] COLUMNS = {
    "#", "Title", "Slug", "Language", "Code", "Status", "Diagnostics"
  };

  private List<PreviewRow> rows = List.of();

  /** Replaces the rows and notifies listeners (EDT or not — model events are just callbacks). */
  public void setRows(List<PreviewRow> newRows) {
    this.rows = List.copyOf(newRows);
    fireTableDataChanged();
  }

  /** The preview row behind a model row (for wiring selection → detail views later). */
  public PreviewRow rowAt(int modelRow) {
    return rows.get(modelRow);
  }

  @Override
  public int getRowCount() {
    return rows.size();
  }

  @Override
  public int getColumnCount() {
    return COLUMNS.length;
  }

  @Override
  public String getColumnName(int column) {
    return COLUMNS[column];
  }

  @Override
  public Object getValueAt(int rowIndex, int columnIndex) {
    PreviewRow row = rows.get(rowIndex);
    return switch (columnIndex) {
      case 0 -> row.index() + 1;
      case 1 -> row.title();
      case 2 -> row.slug();
      case 3 -> row.languageLabel();
      case 4 -> row.codeLength() + " ch · " + row.codeHashPrefix();
      case 5 -> row.status();
      case 6 -> String.join("  ", row.diagnostics());
      default -> "";
    };
  }
}
