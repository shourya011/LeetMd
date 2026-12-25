package com.leetmd.automation.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Login-state detection against fixtures (TASKS P5-1). Detection uses cookie PRESENCE and DOM
 * markers only — no value is ever read into an assertion or log line.
 */
class AuthManagerTest {

  private static FixtureServer server;

  @BeforeAll
  static void setUp() throws Exception {
    server = FixtureServer.start(Path.of("src/test/resources/fixtures/html"));
  }

  @AfterAll
  static void tearDown() {
    server.close();
  }

  @Test
  void signedInDomPlusSessionCookieIsAuthenticated() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=in"));
      addSessionCookie(page);
      assertEquals(AuthState.AUTHENTICATED, AuthManager.detect(page));
    }
  }

  @Test
  void missingCookieIsAnonymousEvenWithDomMarker() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=in")); // DOM says signed in
      assertEquals(AuthState.ANONYMOUS, AuthManager.detect(page), "cookie required too");
    }
  }

  @Test
  void visibleSignInControlIsAnonymousEvenWithCookie() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=out")); // visible "Log in" button
      addSessionCookie(page);
      assertEquals(
          AuthState.ANONYMOUS,
          AuthManager.detect(page),
          "a visible sign-in control wins over a lingering cookie");
    }
  }

  @Test
  void challengeWinsOverEverything() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/challenge.html"));
      addSessionCookie(page);
      assertEquals(AuthState.CHALLENGE_SUSPECTED, AuthManager.detect(page));
    }
  }

  @Test
  void awaitAuthenticatedReturnsWhenHumanFinishesLogin() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=out"));
      Thread bg =
          new Thread(
              () -> {
                try {
                  Thread.sleep(700);
                  page.navigate(server.uri("/problem.html?auth=in"));
                  addSessionCookie(page);
                } catch (Exception ignored) {
                  // test thread will observe the failure via state
                }
              });
      bg.start();
      AuthState state =
          AuthManager.awaitAuthenticated(page, Duration.ofSeconds(15), Duration.ofMillis(200));
      bg.join();
      assertEquals(AuthState.AUTHENTICATED, state, "manual login handoff completes");
    }
  }

  @Test
  void awaitTimesOutAsAnonymous() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?auth=out"));
      long t0 = System.nanoTime();
      AuthState state =
          AuthManager.awaitAuthenticated(page, Duration.ofMillis(600), Duration.ofMillis(150));
      long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
      assertEquals(AuthState.ANONYMOUS, state);
      org.junit.jupiter.api.Assertions.assertTrue(
          elapsedMs >= 550, "bounded wait respected: " + elapsedMs + "ms");
    }
  }

  @Test
  void stateCarriesNoSecrets() {
    // AuthState is a bare enum — by construction it cannot hold a cookie value.
    assertNotEquals("LEETCODE_SESSION", AuthState.AUTHENTICATED.toString());
    assertEquals(3, AuthState.values().length);
  }

  /**
   * Architectural audit (TASKS P5-1 acceptance): no cookie value string can reach the logger or
   * journal from the auth layer — AuthManager has no logger at all, AuthState carries no fields,
   * and LoginFlow logs only fixed phrases.
   */
  @Test
  void architecturalAuditCookieValuesCannotReachLoggerOrJournal() throws Exception {
    Path root = Path.of("src/main/java/com/leetmd/automation/session");
    String authManager = java.nio.file.Files.readString(root.resolve("AuthManager.java"));
    org.junit.jupiter.api.Assertions.assertFalse(
        authManager.contains("Logger"), "AuthManager must not log at all");
    org.junit.jupiter.api.Assertions.assertFalse(
        authManager.contains("slf4j"), "AuthManager must not log at all");
    for (var field : AuthState.class.getDeclaredFields()) {
      if (!field.isEnumConstant() && !field.isSynthetic()) {
        throw new AssertionError("AuthState gained a field: " + field.getName());
      }
    }
    String loginFlow = java.nio.file.Files.readString(root.resolve("LoginFlow.java"));
    org.junit.jupiter.api.Assertions.assertFalse(
        loginFlow.contains(AuthManager.SESSION_COOKIE),
        "LoginFlow must not reference the session cookie name/value");
    org.junit.jupiter.api.Assertions.assertFalse(
        loginFlow.contains("value-never"), "no test secret appears in main sources");
  }

  @Test
  void cloudflareTitleAndBodyDetectedAsChallenge() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/cloudflare.html"));
      assertEquals(AuthState.CHALLENGE_SUSPECTED, AuthManager.detect(page));
    }
  }

  @Test
  void loggedInWithoutAvatarMarkerIsAuthenticated() throws Exception {
    // Real-LeetCode shape: a username shown but NO data-e2e avatar and NO sign-in button.
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/league-logged-in.html"));
      addSessionCookie(page);
      assertEquals(
          AuthState.AUTHENTICATED,
          AuthManager.detect(page),
          "detection must not depend on a specific avatar selector (the old bug)");
    }
  }

  @Test
  void loggedOutWithSignInLinkIsAnonymousEvenWithCookie() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/league-logged-out.html"));
      addSessionCookie(page);
      assertEquals(
          AuthState.ANONYMOUS,
          AuthManager.detect(page),
          "a visible Sign-in control means not authenticated even if a cookie lingers");
    }
  }

  @Test
  void loggedOutWithoutCookieIsAnonymous() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/league-logged-out.html"));
      assertEquals(AuthState.ANONYMOUS, AuthManager.detect(page));
    }
  }

  private static void addSessionCookie(Page page) {
    page.context()
        .addCookies(
            List.of(
                new com.microsoft.playwright.options.Cookie(
                        AuthManager.SESSION_COOKIE, "value-never-asserted-or-logged")
                    .setUrl(server.uri("/problem.html"))
                    .setExpires(System.currentTimeMillis() / 1000.0 + 3600)));
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-auth-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
