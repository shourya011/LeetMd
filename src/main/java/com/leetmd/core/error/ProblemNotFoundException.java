package com.leetmd.core.error;

/** The problem URL did not render a problem page (404/redirect/layout change). */
public class ProblemNotFoundException extends LeetMdException {

  public ProblemNotFoundException(String message) {
    super(message);
  }
}
