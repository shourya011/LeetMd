package com.leetmd.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.leetmd.automation.session.AuthManager;
import com.leetmd.automation.session.AuthState;
import com.leetmd.automation.session.BrowserSession;
import com.leetmd.support.FixtureServer;
import com.leetmd.support.TestProfiles;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * End-to-end auth + automatic-navigation flow against local fixtures, using the REAL bundled
 * Chromium (no live LeetCode — per security rules). Exercises the same {@link
 * BrowserSubmissionDriver} code the production run uses, including the bug that prompted this work:
 * after a human signs in manually, the app must detect AUTHENTICATED instead of looping "please
 * sign in".
 */
class BrowserAuthFlowIntegrationTest {

  private static FixtureServer server;
  private static final Duration TIMEOUT = Duration.ofSeconds(20);

  @BeforeAll
  static void setUp() throws Exception {
    server = FixtureServer.start(Path.of("src/test/resources/fixtures/html"));
  }

  @AfterAll
  static void tearDown() {
    server.close();
  }

  private static BrowserSession newSession() throws Exception {
    Path profile = TestProfiles.create("leetmd-authflow-profile");
    var session = new BrowserSession(new BrowserSession.LaunchSpec(profile, "chromium", true));
    session.launch();
    return session;
  }

  private static void addSessionCookie(Page page, String url) {
    page.context()
        .addCookies(
            List.of(
                new com.microsoft.playwright.options.Cookie(
                        AuthManager.SESSION_COOKIE, "value-never-logged")
                    .setUrl(url)
                    .setExpires(System.currentTimeMillis() / 1000.0 + 3600)));
  }

  @Test
  void openAuthLandingNavigatesAutomatically() throws Exception {
    try (BrowserSession session = newSession()) {
      BrowserSubmissionDriver driver = new BrowserSubmissionDriver(session, TIMEOUT);
      String landing = server.uri("/league-logged-out.html");
      driver.openAuthLanding(landing);
      assertEquals(
          landing, session.page().url(), "browser must navigate to LeetCode automatically");
    }
  }

  @Test
  void loggedOutDetectedBeforeManualLogin() throws Exception {
    try (BrowserSession session = newSession()) {
      BrowserSubmissionDriver driver = new BrowserSubmissionDriver(session, TIMEOUT);
      driver.openAuthLanding(server.uri("/league-logged-out.html"));
      assertEquals(AuthState.ANONYMOUS, driver.detectAuth());
    }
  }

  @Test
  void manualLoginIsDetectedWithoutFalseSignInPrompt() throws Exception {
    try (BrowserSession session = newSession()) {
      BrowserSubmissionDriver driver = new BrowserSubmissionDriver(session, TIMEOUT);
      driver.openAuthLanding(server.uri("/league-logged-out.html"));
      assertEquals(AuthState.ANONYMOUS, driver.detectAuth());

      // The human signs in manually in the real browser window:
      session.page().navigate(server.uri("/league-logged-in.html"));
      addSessionCookie(session.page(), server.uri("/league-logged-in.html"));

      assertEquals(
          AuthState.AUTHENTICATED,
          driver.detectAuth(),
          "after manual login the app must detect AUTHENTICATED, not keep prompting to sign in");
    }
  }

  @Test
  void cloudflareReportedAsChallengeNotSignIn() throws Exception {
    try (BrowserSession session = newSession()) {
      BrowserSubmissionDriver driver = new BrowserSubmissionDriver(session, TIMEOUT);
      driver.openAuthLanding(server.uri("/cloudflare.html"));
      assertEquals(AuthState.CHALLENGE_SUSPECTED, driver.detectAuth());
    }
  }

  @Test
  void awaitLoginCompletesAfterManualSignIn() throws Exception {
    try (BrowserSession session = newSession()) {
      BrowserSubmissionDriver driver = new BrowserSubmissionDriver(session, TIMEOUT);
      driver.openAuthLanding(server.uri("/league-logged-out.html"));
      Thread bg =
          new Thread(
              () -> {
                try {
                  Thread.sleep(600);
                  session.page().navigate(server.uri("/league-logged-in.html"));
                  addSessionCookie(session.page(), server.uri("/league-logged-in.html"));
                } catch (Exception ignored) {
                  // test thread observes the resulting state
                }
              });
      bg.start();
      AuthState state = driver.waitForLogin(Duration.ofSeconds(15));
      bg.join();
      assertEquals(AuthState.AUTHENTICATED, state, "manual login handoff completes the wait");
    }
  }
}
