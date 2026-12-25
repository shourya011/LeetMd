package com.leetmd.core.model;

/**
 * Per-problem lifecycle states — exactly the ARCHITECTURE §8 state diagram (transition-coverage
 * tests pin every state and edge; never renumber or rename without updating that diagram).
 */
public enum RunState {
  PLANNED,
  SKIPPED,
  NAVIGATING,
  LANGUAGE_SELECT,
  CODE_INSERTED,
  RUNNING_CODE,
  INTENT_RECORDED,
  SUBMITTING,
  AWAITING_RESULT,
  RESULT,
  FAILED_PRE_SUBMIT,
  INTERRUPTED
}
