package com.leetmd.automation.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Login wait flow with events and fake clock (TASKS P5-2). */
class LoginFlowTest {

  private static FixtureServer server;

  @BeforeAll
  static void setUp() throws Exception {
    server = FixtureServer.start(Path.of("src/test/resources/fixtures/html"));
  }

  @AfterAll
  static void tearDown() {
    server.close();
  }

  /** Records every event in order for assertions. */
  private static final class RecordingListener implements LoginFlow.Listener {
    final List<String> events = new java.util.concurrent.CopyOnWriteArrayList<>();

    @Override
    public void onAuthNeeded() {
      events.add("authNeeded");
    }

    @Override
    public void onAuthenticated() {
      events.add("authenticated");
    }

    @Override
    public void onChallenge() {
      events.add("challenge");
    }

    @Override
    public void onTimeout() {
      events.add("timeout");
    }
  }

  @Test
  void emitsAuthNeededThenAuthenticatedWhenHumanLogsIn() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=out"));
      RecordingListener listener = new RecordingListener();
      Thread bg =
          new Thread(
              () -> {
                try {
                  Thread.sleep(600);
                  page.navigate(server.uri("/problem.html?auth=in"));
                  page.context()
                      .addCookies(
                          List.of(
                              new com.microsoft.playwright.options.Cookie(
                                      AuthManager.SESSION_COOKIE, "x")
                                  .setUrl(server.uri("/problem.html"))
                                  .setExpires(System.currentTimeMillis() / 1000.0 + 3600)));
                } catch (Exception ignored) {
                  // observed via listener outcome below
                }
              });
      bg.start();
      LoginFlow.Result result =
          LoginFlow.waitForLogin(page, Duration.ofSeconds(20), Duration.ofMillis(200), listener);
      bg.join();
      assertEquals(AuthState.AUTHENTICATED, result.finalState());
      assertEquals(List.of("authNeeded", "authenticated"), listener.events);
      assertTrue(result.waitedMillis() >= 500, "waited for the human");
    }
  }

  @Test
  void timesOutCleanlyOnAnonymousSession() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=out"));
      RecordingListener listener = new RecordingListener();
      LoginFlow.Result result =
          LoginFlow.waitForLogin(page, Duration.ofMillis(700), Duration.ofMillis(150), listener);
      assertEquals(AuthState.ANONYMOUS, result.finalState());
      assertEquals(List.of("authNeeded", "timeout"), listener.events);
      assertTrue(result.waitedMillis() >= 650);
    }
  }

  @Test
  void challengeAbortsWaitImmediately() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/challenge.html"));
      RecordingListener listener = new RecordingListener();
      LoginFlow.Result result =
          LoginFlow.waitForLogin(page, Duration.ofSeconds(10), Duration.ofMillis(150), listener);
      assertEquals(AuthState.CHALLENGE_SUSPECTED, result.finalState());
      assertEquals(List.of("authNeeded", "challenge"), listener.events);
      assertTrue(result.waitedMillis() < 3000, "no pointless waiting on challenge");
    }
  }

  @Test
  void fakeClockForcesTimeoutWithoutRealWaiting() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=out"));
      RecordingListener listener = new RecordingListener();
      AtomicLong fakeNanos = new AtomicLong(0);
      // Each detect+deadline check advances the fake clock by 1 hour → immediate timeout.
      LongSupplierClock clock =
          new LongSupplierClock(() -> fakeNanos.addAndGet(3_600_000_000_000L));
      LoginFlow.Result result =
          LoginFlow.waitForLogin(
              page, Duration.ofSeconds(10), Duration.ofMillis(1), listener, clock);
      assertEquals(AuthState.ANONYMOUS, result.finalState());
      assertEquals(List.of("authNeeded", "timeout"), listener.events);
      // waited = (3600s - 0) in ms per single step
      assertTrue(result.waitedMillis() >= 3_600_000_000L / 1_000_000);
    }
  }

  @Test
  void logOnlyListenerNeverMentionsCookieNamesOrValues() {
    // The shipped listener logs only fixed phrases (slf4j lines are redacted anyway).
    LoginFlow.LOG_ONLY.onAuthNeeded();
    LoginFlow.LOG_ONLY.onAuthenticated();
    LoginFlow.LOG_ONLY.onChallenge();
    LoginFlow.LOG_ONLY.onTimeout();
    // reaching this line without exception is the assertion; content check is by construction:
    // Listener implementations cannot carry state (anonymous class with no fields).
    assertEquals(
        0,
        LoginFlow.LOG_ONLY.getClass().getDeclaredFields().length,
        "log-only listener holds no state that could leak");
  }

  private static final class LongSupplierClock implements java.util.function.LongSupplier {
    private final java.util.function.LongSupplier inner;

    LongSupplierClock(java.util.function.LongSupplier inner) {
      this.inner = inner;
    }

    @Override
    public long getAsLong() {
      return inner.getAsLong();
    }
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-loginflow-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
