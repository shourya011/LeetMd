package com.leetmd.ui;

import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import com.leetmd.run.RunEvent;
import com.leetmd.run.RunListener;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.table.AbstractTableModel;

/**
 * Per-problem progress rows for the run screen (TASKS P9-2). Implements {@link RunListener} and
 * applies updates synchronously under its own lock; the {@link RunPanel} ticker repaints on the
 * EDT, so no Swing call ever happens on the orchestrator thread.
 */
public final class RunProgressModel extends AbstractTableModel implements RunListener {

  /** One problem's line in the progress table. */
  public record Row(String slug, RunState state, Verdict verdict, String note) {}

  private static final String[] COLUMNS = {"#", "Problem", "State", "Verdict", "Note"};

  /** Where the run is in the human-login dance (P9-4). */
  public enum AuthPhase {
    NONE,
    WAITING,
    CHALLENGE,
    SIGNED_IN
  }

  private final Map<String, Row> rows = new LinkedHashMap<>();
  private String currentStep = "Waiting to start…";
  private AuthPhase authPhase = AuthPhase.NONE;
  private long authSinceMillis;

  @Override
  public void onEvent(RunEvent event) {
    synchronized (this) {
      switch (event.type()) {
        case RUN_STARTED -> {
          currentStep = "Run started";
          authPhase = AuthPhase.NONE;
        }
        case PROBLEM_STATE -> {
          if (event.slug() != null) {
            upsert(event.slug(), event.state(), event.verdict(), event.message());
            currentStep = event.slug() + " — " + event.state();
          }
        }
        case PROBLEM_FINISHED -> {
          if (event.slug() != null) {
            upsert(event.slug(), event.state(), event.verdict(), event.message());
            currentStep =
                event.slug()
                    + " — "
                    + event.state()
                    + (event.verdict() == null ? "" : " (" + event.verdict() + ")");
          }
        }
        case RUN_PAUSED -> currentStep = "Paused";
        case RUN_RESUMED -> currentStep = "Resumed";
        case RUN_CANCELLED -> currentStep = "Cancelled";
        case RUN_COMPLETED -> currentStep = "Run completed";
        case AUTH_NEEDED -> {
          currentStep = "Waiting for you to sign in to LeetCode…";
          if (authPhase != AuthPhase.WAITING) {
            authPhase = AuthPhase.WAITING;
            authSinceMillis = System.currentTimeMillis();
          }
        }
        case AUTH_OK -> {
          currentStep = "Signed in — continuing";
          authPhase = AuthPhase.SIGNED_IN;
        }
        case CHALLENGE_DETECTED -> {
          currentStep = "Security challenge — complete it in the browser window";
          authPhase = AuthPhase.CHALLENGE;
          authSinceMillis = System.currentTimeMillis();
        }
        case CHALLENGE_CLEARED -> {
          currentStep = "Challenge cleared — continuing";
          authPhase = AuthPhase.WAITING;
          authSinceMillis = System.currentTimeMillis();
        }
        case WARNING -> currentStep = event.message() == null ? "Warning" : event.message();
      }
    }
  }

  private void upsert(String slug, RunState state, Verdict verdict, String note) {
    Row old = rows.get(slug);
    rows.put(
        slug,
        new Row(
            slug,
            state,
            verdict != null ? verdict : (old == null ? null : old.verdict()),
            note != null ? note : (old == null ? null : old.note())));
  }

  /** Human-readable description of what the run is doing right now (for the step label). */
  public synchronized String currentStep() {
    return currentStep;
  }

  /** Current login/challenge phase for the auth banner (P9-4). */
  public synchronized AuthPhase authPhase() {
    return authPhase;
  }

  /** Test seam: pretend the current auth phase started earlier (expiry tests). */
  public synchronized void backdateAuthForTests(long epochMillis) {
    this.authSinceMillis = epochMillis;
  }

  /** When the current auth phase began (millis epoch) — drives the countdown. */
  public synchronized long authSinceMillis() {
    return authSinceMillis;
  }

  /** Immutable snapshot of the rows (tests + any secondary views). */
  public synchronized List<Row> snapshot() {
    return List.copyOf(new ArrayList<>(rows.values()));
  }

  public synchronized RunState stateOf(String slug) {
    Row row = rows.get(slug);
    return row == null ? null : row.state();
  }

  public synchronized int indexOfSlug(String slug) {
    int i = 0;
    for (String key : rows.keySet()) {
      if (key.equals(slug)) {
        return i;
      }
      i++;
    }
    return -1;
  }

  @Override
  public synchronized int getRowCount() {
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
  public synchronized Object getValueAt(int rowIndex, int columnIndex) {
    Row row = new ArrayList<>(rows.values()).get(rowIndex);
    return switch (columnIndex) {
      case 0 -> rowIndex + 1;
      case 1 -> row.slug();
      case 2 -> row.state() == null ? "" : row.state().name();
      case 3 -> row.verdict() == null ? "" : row.verdict().label();
      case 4 -> row.note() == null ? "" : row.note();
      default -> "";
    };
  }
}
