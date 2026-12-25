package com.leetmd.automation.pages;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Candidate-selector resolution and bounded waits against the local fixture page. */
class PageSupportTest {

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
  void findsFirstPresentCandidate() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html"));
      var loc = PageSupport.firstPresent(page, Selectors.PROBLEM_TITLE, Duration.ofSeconds(5));
      assertNotNull(loc, "fixture title must be found");
      assertTrue(loc.isVisible());
    }
  }

  @Test
  void returnsNullAfterTimeoutWhenNothingMatches() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html")); // challenge hidden by default
      long t0 = System.nanoTime();
      var loc = PageSupport.firstPresent(page, Selectors.CHALLENGE, Duration.ofMillis(400));
      long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
      assertNull(loc);
      assertTrue(elapsedMs >= 350, "must wait for the timeout, waited " + elapsedMs + "ms");
    }
  }

  @Test
  void anyPresentDistinguishesChallengeFixture() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?challenge=1"));
      assertTrue(PageSupport.anyPresent(page, Selectors.CHALLENGE), "challenge visible here");
      page.navigate(server.uri("/problem.html"));
      assertFalse(PageSupport.anyPresent(page, Selectors.CHALLENGE), "challenge hidden here");
    }
  }

  @Test
  void waitUntilStopsAtDeadline() {
    long t0 = System.nanoTime();
    boolean ok = PageSupport.waitUntil(() -> false, Duration.ofMillis(300));
    long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
    assertFalse(ok);
    assertTrue(elapsedMs >= 250, "bounded wait respected: " + elapsedMs + "ms");
  }

  @Test
  void requirePresentThrowsWithSelectorList() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html"));
      var ex =
          org.junit.jupiter.api.Assertions.assertThrows(
              com.leetmd.core.error.PageInteractionException.class,
              () ->
                  PageSupport.requirePresent(
                      page,
                      List.of("[data-e2e='does-not-exist']"),
                      Duration.ofMillis(200),
                      "Ghost widget"));
      assertTrue(ex.getMessage().contains("Ghost widget"));
      assertTrue(ex.getMessage().contains("does-not-exist"));
      assertTrue(ex.getMessage().contains("problem.html"), "message carries the URL");
    }
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-pagesupport-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
