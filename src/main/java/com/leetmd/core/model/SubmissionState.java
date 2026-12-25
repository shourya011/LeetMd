package com.leetmd.core.model;

/**
 * Journal record states (ARCHITECTURE §10.2). Only these two are ever written; everything else
 * (dangling intent → INTERRUPTED) is derived by the recovery scan.
 */
public enum SubmissionState {
  INTENT_RECORDED,
  RESULT
}
