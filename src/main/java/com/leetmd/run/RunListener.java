package com.leetmd.run;

/** Receives orchestrator events; the UI impl marshals to the EDT (never blocks the run). */
@FunctionalInterface
public interface RunListener {
  void onEvent(RunEvent event);
}
