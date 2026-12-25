package com.leetmd.core.error;

/**
 * A CAPTCHA / security challenge is on the page. LeetMd stops and hands control to the human
 * (ADR-018): it never attempts to solve, dismiss, or bypass a challenge (NFR security).
 */
public class ChallengeDetectedException extends LeetMdException {

  public ChallengeDetectedException(String message) {
    super(message);
  }
}
