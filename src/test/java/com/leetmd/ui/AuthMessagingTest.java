package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Auth/challenge copy (TASKS P9-4, ADR-018): honest wording, countdown, next steps. */
class AuthMessagingTest {

  @Test
  void loginWaitBannerCountsDownWithTheWindow() {
    String banner = AuthMessaging.loginWaitBanner(599_000);
    assertTrue(banner.contains("Sign in to LeetCode"), banner);
    assertTrue(banner.contains("9:59"), banner);
    assertTrue(banner.contains("left"), banner);
    // never negative
    assertTrue(AuthMessaging.loginWaitBanner(-1).contains("0:00"));
  }

  @Test
  void challengeInstructionsNeverOfferToSolveItForTheUser() {
    String text = AuthMessaging.challengeInstructions();
    assertTrue(text.contains("yourself"), "human must do it: " + text);
    assertTrue(text.contains("never tries to solve it"), text);
    assertTrue(text.contains("Nothing is submitted"), text);
    assertFalse(text.toLowerCase().contains("click submit"), text);
    assertFalse(text.toLowerCase().contains("auto-solve"), text);
  }

  @Test
  void challengeBannerIsShortAndHonest() {
    String banner = AuthMessaging.challengeBanner();
    assertTrue(banner.contains("paused"), banner);
    assertTrue(banner.contains("browser window"), banner);
  }

  @Test
  void timeoutNextStepsGiveAConcreteWayForwardAndReassureAboutSubmissions() {
    String text = AuthMessaging.timeoutNextSteps(600);
    assertTrue(text.contains("600s"), text);
    assertTrue(text.contains("Next steps"), text);
    assertTrue(text.contains("nothing was submitted"), text);
    assertTrue(text.contains("sign in"), text);
    assertTrue(text.contains("new run"), text);
  }
}
