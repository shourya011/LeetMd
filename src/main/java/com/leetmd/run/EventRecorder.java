package com.leetmd.run;

import com.leetmd.core.model.RunState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Accumulates the typed {@link RunEvent} stream for the UI (progress panel) and for report/test
 * assertions (TASKS P8-5). Thread-safe: events may arrive from the run thread while the UI reads.
 */
public final class EventRecorder implements RunListener {

  private final List<RunEvent> events = Collections.synchronizedList(new ArrayList<>());

  @Override
  public void onEvent(RunEvent event) {
    events.add(event);
  }

  /** Immutable snapshot in arrival order. */
  public List<RunEvent> snapshot() {
    synchronized (events) {
      return List.copyOf(events);
    }
  }

  public void reset() {
    events.clear();
  }

  /** Latest state per slug (progress table backing data). */
  public Map<String, RunState> latestStates() {
    Map<String, RunState> out = new LinkedHashMap<>();
    synchronized (events) {
      for (RunEvent e : events) {
        if (e.slug() != null && e.state() != null) {
          out.put(e.slug(), e.state());
        }
      }
    }
    return out;
  }

  /** Number of events of one type (UI badges, tests). */
  public long count(RunEvent.Type type) {
    synchronized (events) {
      return events.stream().filter(e -> e.type() == type).count();
    }
  }

  public boolean contains(RunEvent.Type type, String messageSubstring) {
    synchronized (events) {
      return events.stream()
          .anyMatch(
              e ->
                  e.type() == type
                      && e.message() != null
                      && e.message().contains(messageSubstring));
    }
  }
}
