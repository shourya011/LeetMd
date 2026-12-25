package com.leetmd.automation.pages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.core.error.PageInteractionException;
import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Read-only submissions check (TASKS P8-2): suggests whether an interrupted submission landed — and
 * proves automation never interacts with the page (fixture click counter = 0).
 */
class SubmissionsPageTest {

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
  void readsRecentRowsWithoutAnyClick() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      List<SubmissionsPage.RecentSubmission> rows =
          SubmissionsPage.recent(page, server.uri("/submissions.html"), TIMEOUT);
      assertEquals(3, rows.size());
      assertTrue(SubmissionsPage.suggestsLanded(rows), "an Accepted row suggests it landed");
      assertFalse(SubmissionsPage.suggestsLanded(rows.subList(1, 2)), "Wrong Answer alone: no");
      assertEquals(
          "0",
          page.evaluate("() => String(window.__clickCount())"),
          "READ-ONLY: zero clicks during the whole check");
    }
  }

  @Test
  void emptyListIsEmptyNotAnError() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      List<SubmissionsPage.RecentSubmission> rows =
          SubmissionsPage.recent(page, server.uri("/submissions.html?empty=1"), TIMEOUT);
      assertTrue(rows.isEmpty());
      assertFalse(SubmissionsPage.suggestsLanded(rows));
      assertEquals("0", page.evaluate("() => String(window.__clickCount())"));
    }
  }

  @Test
  void signedOutAbortsWithoutReading() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      var ex =
          assertThrows(
              PageInteractionException.class,
              () ->
                  SubmissionsPage.recent(page, server.uri("/submissions.html?auth=out"), TIMEOUT));
      assertTrue(ex.getMessage().contains("signed in"), ex.getMessage());
      assertEquals("0", page.evaluate("() => String(window.__clickCount())"));
    }
  }

  @Test
  void challengeAbortsReadonlyCheck() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      var ex =
          assertThrows(
              ChallengeDetectedException.class,
              () ->
                  SubmissionsPage.recent(
                      page, server.uri("/submissions.html?challenge=1"), TIMEOUT));
      assertTrue(ex.getMessage().contains("read-only check stopped"), ex.getMessage());
      assertEquals(
          "0",
          page.evaluate("() => String(window.__clickCount())"),
          "never touches a challenge page");
    }
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-subs-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    // AuthManager.detect requires BOTH a visible avatar and a session cookie (see AuthManagerTest).
    s.page()
        .context()
        .addCookies(
            List.of(
                new com.microsoft.playwright.options.Cookie(
                        com.leetmd.automation.session.AuthManager.SESSION_COOKIE,
                        "value-never-asserted-or-logged")
                    .setUrl(server.uri("/submissions.html"))
                    .setExpires(System.currentTimeMillis() / 1000.0 + 3600)));
    return s;
  }
}
