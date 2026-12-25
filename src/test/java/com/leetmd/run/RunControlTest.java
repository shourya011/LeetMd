package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class RunControlTest {

  @Test
  void pauseResumeCancelSemantics() throws Exception {
    RunControl c = new RunControl();
    assertFalse(c.isPaused());
    assertFalse(c.isCancelled());
    c.ensureNotCancelled();

    c.pause();
    assertTrue(c.isPaused());
    c.resume();
    assertFalse(c.isPaused());

    c.pause();
    c.cancel(); // cancel must win over pause
    assertTrue(c.isCancelled());
    assertFalse(c.isPaused());
    assertThrows(RunControl.RunCancelledException.class, c::ensureNotCancelled);
  }

  @Test
  void awaitIfPausedUnblocksOnResumeAndHonoursCancel() throws Exception {
    RunControl c = new RunControl();
    c.pause();
    AtomicBoolean done = new AtomicBoolean(false);
    Thread waiter =
        new Thread(
            () -> {
              c.awaitIfPaused();
              done.set(true);
            });
    waiter.start();
    Thread.sleep(150);
    assertFalse(done.get(), "still paused");
    c.resume();
    waiter.join(3000);
    assertTrue(done.get(), "resume unblocks");

    // cancel while paused also unblocks
    RunControl c2 = new RunControl();
    c2.pause();
    AtomicBoolean done2 = new AtomicBoolean(false);
    Thread waiter2 =
        new Thread(
            () -> {
              c2.awaitIfPaused();
              done2.set(true);
            });
    waiter2.start();
    Thread.sleep(150);
    c2.cancel();
    waiter2.join(3000);
    assertTrue(done2.get(), "cancel unblocks a paused wait");
  }
}
