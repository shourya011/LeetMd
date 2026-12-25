package com.leetmd.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.run.RunControl;
import com.leetmd.run.RunEvent;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Run controls (TASKS P9-2): buttons drive the real RunControl; states gate enablement. */
class RunPanelTest {

  @Test
  void controlsAreDeadBeforeBind() {
    RunPanel panel = new RunPanel(new RunProgressModel());
    assertFalse(panel.pauseButton().isEnabled());
    assertFalse(panel.resumeButton().isEnabled());
    assertFalse(panel.cancelButton().isEnabled());
    assertFalse(panel.retryButton().isVisible());
  }

  @Test
  void pauseResumeCancelDriveTheBoundControl() {
    RunPanel panel = new RunPanel(new RunProgressModel());
    RunControl control = new RunControl();
    panel.bind(control, System.currentTimeMillis(), null);

    assertTrue(panel.pauseButton().isEnabled());
    assertTrue(panel.cancelButton().isEnabled());
    assertFalse(panel.resumeButton().isEnabled(), "not paused yet");

    panel.onPause();
    assertTrue(control.isPaused(), "Pause must pause the real control");
    assertFalse(panel.pauseButton().isEnabled());
    assertTrue(panel.resumeButton().isEnabled());

    panel.onResume();
    assertFalse(control.isPaused());
    assertTrue(panel.pauseButton().isEnabled());

    panel.onCancel();
    assertTrue(control.isCancelled());
    assertFalse(panel.cancelButton().isEnabled());
    assertFalse(panel.pauseButton().isEnabled());
    assertFalse(panel.resumeButton().isEnabled());
  }

  @Test
  void finishedRunLocksControlsAndOffersRetry() {
    RunPanel panel = new RunPanel(new RunProgressModel());
    RunControl control = new RunControl();
    AtomicInteger retries = new AtomicInteger();
    panel.bind(control, System.currentTimeMillis(), retries::incrementAndGet);
    panel.markFinished("COMPLETED — submitted 2, accepted 2");

    assertFalse(panel.pauseButton().isEnabled());
    assertFalse(panel.resumeButton().isEnabled());
    assertFalse(panel.cancelButton().isEnabled());
    assertTrue(panel.retryButton().isVisible());
    assertTrue(panel.retryButton().isEnabled());
    assertEquals("COMPLETED — submitted 2, accepted 2", panel.outcomeText());

    panel.onRetry();
    assertEquals(1, retries.get(), "Retry must fire the restart callback");

    // finished panels ignore stray pause/cancel
    panel.onPause();
    assertFalse(control.isPaused());
  }

  @Test
  void authBannerShowsCountdownWhileWaitingForLogin() throws Exception {
    RunProgressModel model = new RunProgressModel();
    RunPanel panel = new RunPanel(model, 600_000L); // 10-minute auth wait
    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "sign in"));
    panel.refreshForTests();
    String banner = panel.authBannerText();
    assertTrue(banner.contains("Sign in to LeetCode"), banner);
    assertTrue(banner.contains("9:5") || banner.contains("10:00"), banner);

    // challenge phase: banner switches, dialog suppressed headless
    model.onEvent(RunEvent.of(RunEvent.Type.CHALLENGE_DETECTED, "challenge"));
    panel.refreshForTests();
    assertTrue(panel.authBannerText().contains("challenge"), panel.authBannerText());

    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_OK, "in"));
    panel.refreshForTests();
    assertTrue(panel.authBannerText().contains("Signed in"), panel.authBannerText());
  }

  @Test
  void expiredLoginWaitShowsNextStepsInTheBanner() {
    RunProgressModel model = new RunProgressModel();
    RunPanel panel = new RunPanel(model, 50L); // tiny wait for the test
    model.onEvent(RunEvent.of(RunEvent.Type.AUTH_NEEDED, "sign in"));
    // backdate the phase so the wait has already expired
    model.backdateAuthForTests(System.currentTimeMillis() - 10_000);
    panel.refreshForTests();
    String banner = panel.authBannerText();
    assertTrue(banner.contains("expired"), banner);
    assertTrue(banner.contains("Next steps"), banner);
    assertTrue(banner.contains("nothing was submitted"), banner);
  }

  @Test
  void elapsedFormatsAsClockTime() {
    assertEquals("0:00", RunPanel.formatElapsed(0));
    assertEquals("0:00", RunPanel.formatElapsed(999));
    assertEquals("1:05", RunPanel.formatElapsed(65_000));
    assertEquals("1:02:03", RunPanel.formatElapsed(3_723_000));
    assertEquals("0:00", RunPanel.formatElapsed(-5));
  }
}
