package com.leetmd.automation.session;

/**
 * Outcome of a login-state check. Carries NO cookie values or tokens — detection results are
 * presence/absence only (NFR privacy; cookie values are never read into memory for logging).
 */
public enum AuthState {
  /** Both a LeetCode session cookie and a signed-in DOM marker are present. */
  AUTHENTICATED,
  /** Not signed in (missing cookie and/or signed-in DOM marker). */
  ANONYMOUS,
  /** A CAPTCHA/security challenge is showing — stop and hand over to the human. */
  CHALLENGE_SUSPECTED
}
