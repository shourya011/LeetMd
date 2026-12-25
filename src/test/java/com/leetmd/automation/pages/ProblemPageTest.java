package com.leetmd.automation.pages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.ProblemNotFoundException;
import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Problem page opening, 404 handling, and challenge stop (TASKS P5-3, P5-4). */
class ProblemPageTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);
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
  void opensProblemAndReturnsTitle() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      var title = ProblemPage.open(page, server.uri("/problem.html?slug=two-sum"), TIMEOUT);
      assertTrue(title.isVisible());
      assertEquals("two-sum", ProblemPage.titleText(page));
    }
  }

  @Test
  void missingProblemThrowsNotFound() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      var ex =
          assertThrows(
              ProblemNotFoundException.class,
              () -> ProblemPage.open(page, server.uri("/problem.html?noproblem=1"), TIMEOUT));
      assertTrue(ex.getMessage().contains("No problem title"), ex.getMessage());
      assertTrue(ex.getMessage().contains("404"), "guidance mentions the likely cause");
    }
  }

  @Test
  void challengeStopsBeforeTitleWait() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      var ex =
          assertThrows(
              ChallengeDetectedException.class,
              () -> ProblemPage.open(page, server.uri("/challenge.html"), TIMEOUT));
      assertTrue(ex.getMessage().contains("never bypasses"), ex.getMessage());
      assertTrue(ex.getMessage().contains("manually"), "tells the user what to do");
    }
  }

  @Test
  void loadedPageWithoutTitleSelectorStillOpens() throws Exception {
    // Regression (live two-sum run misreported as "Problem Not Found"): no PROBLEM_TITLE
    // selector matches, but the editor/Run Code controls prove the page loaded.
    try (var session = newSession()) {
      Page page = session.page();
      var proof = ProblemPage.open(page, server.uri("/problem-no-title.html"), TIMEOUT);
      assertTrue(proof.isVisible(), "returns a visible load-proof element");
    }
  }

  @Test
  void cloudflarePageIsChallengeNotNotFound() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      assertThrows(
          ChallengeDetectedException.class,
          () -> ProblemPage.open(page, server.uri("/cloudflare.html"), TIMEOUT));
    }
  }

  @Test
  void slowPageTimesOutAsPageInteractionError() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      var ex =
          assertThrows(
              com.leetmd.core.error.PageInteractionException.class,
              () ->
                  ProblemPage.open(
                      page,
                      server.uri("/problem.html?slug=two-sum&__delay=2500"),
                      Duration.ofMillis(700)));
      assertTrue(ex.getMessage().contains("Navigation"), ex.getMessage());
      assertTrue(ex.getMessage().contains("two-sum"), "message carries the URL");
    }
  }

  @Test
  void challengeHiddenParamDoesNotTrigger() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      ProblemPage.open(page, server.uri("/problem.html?challenge=0"), TIMEOUT);
      assertEquals("Two Sum", ProblemPage.titleText(page), "normal page opens cleanly");
    }
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-problem-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
