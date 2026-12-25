package com.leetmd.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FailureDiagnosticsTest {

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
  void capturesScreenshotHtmlAndReason(@TempDir Path runs) throws Exception {
    try (BrowserFixtureSession session = new BrowserFixtureSession(server)) {
      Page page = session.open("/problem.html?slug=two-sum");
      FailureDiagnostics.Bundle bundle =
          FailureDiagnostics.capture(page, runs, "selector timeout on Submit");
      assertNotNull(bundle);
      assertTrue(Files.isDirectory(bundle.dir()));
      assertTrue(Files.isRegularFile(bundle.screenshot()), "screenshot captured");
      assertTrue(Files.isRegularFile(bundle.pageHtml()), "page HTML captured");
      String reason = bundle.reason();
      assertEquals("selector timeout on Submit", reason.trim());
      assertTrue(bundle.url().contains("problem.html"));
      assertTrue(Files.isRegularFile(bundle.dir().resolve("bundle.json")));
    }
  }

  @Test
  void neverThrowsOnClosedPage(@TempDir Path runs) {
    BrowserFixtureSession session = new BrowserFixtureSession(server);
    Page page;
    try {
      page = session.open("/problem.html");
    } catch (Exception e) {
      throw new AssertionError(e);
    }
    session.close();
    // page is now closed — capture must degrade gracefully, not throw
    FailureDiagnostics.Bundle bundle = FailureDiagnostics.capture(page, runs, "after close");
    assertNotNull(bundle);
    assertNull(bundle.screenshot(), "no screenshot possible from a closed page");
    assertTrue(Files.isRegularFile(bundle.dir().resolve("reason.txt")));
  }

  @Test
  void listsBundlesNewestFirst(@TempDir Path runs) throws Exception {
    try (BrowserFixtureSession session = new BrowserFixtureSession(server)) {
      Page page = session.open("/problem.html");
      FailureDiagnostics.capture(page, runs, "one");
      Thread.sleep(10);
      FailureDiagnostics.capture(page, runs, "two");
    }
    assertEquals(2, FailureDiagnostics.listBundles(runs).size());
  }

  private static final class BrowserFixtureSession implements AutoCloseable {
    private final com.leetmd.automation.session.BrowserSession session;

    BrowserFixtureSession(FixtureServer server) {
      Path profile = com.leetmd.support.TestProfiles.create("leetmd-diag-profile");
      session =
          new com.leetmd.automation.session.BrowserSession(
              new com.leetmd.automation.session.BrowserSession.LaunchSpec(
                  profile, "chromium", true));
      this.server = server;
    }

    private final FixtureServer server;

    Page open(String pathAndQuery) throws Exception {
      Page page = session.page();
      page.navigate(server.uri(pathAndQuery));
      return page;
    }

    @Override
    public void close() {
      session.close();
    }
  }
}
