package com.leetmd.automation.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.BrowserLaunchException;
import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end browser lifecycle against local fixtures (headless bundled Chromium): launch,
 * navigate, profile persistence (cookies survive restart — P0-1 partial evidence), profile lock
 * detection, close. No network beyond loopback.
 */
class BrowserSessionTest {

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
  void launchNavigateClose(@TempDir Path profile) throws Exception {
    BrowserSession session =
        new BrowserSession(new BrowserSession.LaunchSpec(profile, "chromium", true));
    try {
      BrowserContext ctx = session.launch();
      assertNotNull(ctx);
      Page page = session.page();
      page.navigate(server.uri("/problem.html?slug=two-sum"));
      page.waitForSelector("[data-e2e='problem-title']");
      assertEquals("two-sum", page.textContent("[data-e2e='problem-title']"));
      assertTrue(session.isRunning());
    } finally {
      session.close();
    }
    assertFalse(session.isRunning());
  }

  @Test
  void launchIsIdempotent(@TempDir Path profile) throws Exception {
    try (BrowserSession session =
        new BrowserSession(new BrowserSession.LaunchSpec(profile, "chromium", true))) {
      BrowserContext first = session.launch();
      BrowserContext second = session.launch();
      assertEquals(first, second, "second launch must reuse the context");
    }
  }

  @Test
  void profileCookiesPersistAcrossRestarts(@TempDir Path profile) throws Exception {
    String url = server.uri("/problem.html");
    double expiry = System.currentTimeMillis() / 1000.0 + 86400; // real cookies have expiry
    try (BrowserSession session =
        new BrowserSession(new BrowserSession.LaunchSpec(profile, "chromium", true))) {
      BrowserContext ctx = session.launch();
      ctx.addCookies(
          List.of(
              new com.microsoft.playwright.options.Cookie("fixture-session", "persist-me")
                  .setUrl(url)
                  .setExpires(expiry)));
    }
    // restart with the same profile directory
    try (BrowserSession session =
        new BrowserSession(new BrowserSession.LaunchSpec(profile, "chromium", true))) {
      BrowserContext ctx = session.launch();
      List<com.microsoft.playwright.options.Cookie> cookies = ctx.cookies(url);
      assertTrue(
          cookies.stream()
              .anyMatch(c -> "fixture-session".equals(c.name) && "persist-me".equals(c.value)),
          "expiring cookie must survive a session restart (persistent profile works)");
    }
  }

  @Test
  void profileInUseErrorIsActionable() {
    // Chromium's lock behaviour varies by platform (double-launch is tolerated in some
    // environments), so the classification is tested directly against realistic messages.
    var spec = new BrowserSession.LaunchSpec(Path.of("/tmp/leetmd-profile"), "chromium", true);
    var inUse =
        BrowserSession.interpret(
            spec,
            "chromium",
            new RuntimeException(
                "Failed to create process singleton: process already running (profile lock)"));
    assertTrue(inUse.getMessage().contains("profile is in use"), inUse.getMessage());
    assertTrue(inUse.getMessage().contains("/tmp/leetmd-profile"));

    var other =
        BrowserSession.interpret(
            spec, "chromium", new RuntimeException("libnss3.so: cannot open shared object file"));
    assertTrue(other.getMessage().contains("failed to start"), other.getMessage());
    assertTrue(other.getMessage().contains("libnss3.so"), "original cause must be surfaced");
    assertTrue(other.getMessage().contains("chromium"), "must suggest a channel switch");
  }

  @Test
  void missingSystemChannelGivesActionableError() {
    // Empty Windows install environment yields no candidates, independent of host-installed
    // browsers → chrome→msedge fallback must end in a clear BrowserLaunchException.
    var ex =
        org.junit.jupiter.api.Assertions.assertThrows(
            BrowserLaunchException.class,
            () -> BrowserSession.resolveChannel("chrome", "Windows 11", java.util.Map.of()));
    assertTrue(ex.getMessage().contains("No supported browser found"), ex.getMessage());
    assertTrue(ex.getMessage().contains("chromium"), "must mention the channel switch option");
  }

  @Test
  void chromiumChannelNeverTouchesSystem() throws Exception {
    assertEquals(
        "chromium", BrowserSession.resolveChannel("chromium", "Linux", java.util.Map.of()));
    assertEquals(
        "chromium", BrowserSession.resolveChannel("CHROMIUM", "Windows 11", java.util.Map.of()));
  }

  @Test
  void blankChannelDefaultsToChrome() {
    var ex =
        org.junit.jupiter.api.Assertions.assertThrows(
            BrowserLaunchException.class,
            () -> BrowserSession.resolveChannel("", "Windows 11", java.util.Map.of()));
    assertTrue(ex.getMessage().contains("No supported browser found"));
  }
}
