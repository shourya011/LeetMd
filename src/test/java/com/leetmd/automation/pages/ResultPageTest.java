package com.leetmd.automation.pages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.PageInteractionException;
import com.leetmd.core.model.Verdict;
import com.leetmd.run.VerdictReader;
import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Run/submit/verdict flows against fixtures + fake-clock timeout (TASKS P7-4). */
class ResultPageTest {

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
  void runClickReturnsRunOutput() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?slug=two-sum"));
      String out = ResultPage.runCode(page, Duration.ofSeconds(5), Duration.ofSeconds(10));
      assertTrue(out.contains("Accepted"), "raw run output: " + out);
      assertTrue(out.contains("Run Code Result"));
    }
  }

  @Test
  void runCompileErrorSurfacesRawText() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?slug=x&runresult=Compile%20Error"));
      String out = ResultPage.runCode(page, Duration.ofSeconds(5), Duration.ofSeconds(10));
      assertEquals(Verdict.COMPILATION_ERROR, VerdictReader.read(out), out);
    }
  }

  @Test
  void submitThenAwaitTerminalVerdictSkipsInProgressText() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/problem.html?slug=two-sum&verdict=Wrong%20Answer&delay=400"));
      ResultPage.clickSubmit(page, Duration.ofSeconds(5));
      String text =
          ResultPage.awaitVerdictText(page, Duration.ofMillis(100), Duration.ofSeconds(15));
      assertTrue(text.contains("Wrong Answer"), "terminal verdict: " + text);
      assertEquals(Verdict.WRONG_ANSWER, VerdictReader.read(text));
      // the "Pending…" phase must have been skipped, not returned as a verdict
      assertFalse(ResultPage.isInProgress(text));
    }
  }

  @ParameterizedTest
  @CsvSource({
    "Accepted,ACCEPTED",
    "'Wrong Answer',WRONG_ANSWER",
    "'Time Limit Exceeded',TIME_LIMIT_EXCEEDED",
    "'Compilation Error',COMPILATION_ERROR"
  })
  void liveVerdictIsDetectedByTextScan(String verdictParam, String expectedVerdict)
      throws Exception {
    // Regression (live run 2026-12-25): on real LeetCode there is no [data-e2e='verdict'] /
    // #submission-status element — the verdict is plain panel text ("Accepted 28/28 testcases
    // passed"). Selector-only detection timed out after 120 s and misreported Accepted
    // submissions as Submission Failed. The fixture has NO verdict selector by design.
    try (var session = newSession()) {
      Page page = session.page();
      String enc = verdictParam.replace(" ", "%20");
      page.navigate(server.uri("/live-verdict.html?verdict=" + enc + "&delay=400"));
      ResultPage.clickSubmit(page, Duration.ofSeconds(5));
      String text =
          ResultPage.awaitVerdictText(page, Duration.ofMillis(100), Duration.ofSeconds(15));
      assertTrue(
          text.contains(verdictParam), "terminal verdict text detected via scan: '" + text + "'");
      assertEquals(Verdict.valueOf(expectedVerdict), VerdictReader.read(text), "raw=" + text);
    }
  }

  @Test
  void liveRunOutputIsDetectedByTextScan() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/live-verdict.html?verdict=Accepted&delay=300"));
      String out = ResultPage.runCode(page, Duration.ofSeconds(5), Duration.ofSeconds(10));
      assertEquals(Verdict.ACCEPTED, VerdictReader.read(out), "raw run output: " + out);
    }
  }

  @Test
  void submitButtonMissingIsDefiniteNoClickError() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/404.html")); // no buttons at all
      var ex =
          assertThrows(
              PageInteractionException.class,
              () -> ResultPage.clickSubmit(page, Duration.ofMillis(500)));
      assertTrue(ex.getMessage().contains("Submit button"), ex.getMessage());
      assertTrue(ex.getMessage().contains("404.html"), "carries the URL");
    }
  }

  @Test
  void fakeClockTimeoutReturnsBlankWithoutRealWaiting() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/404.html")); // no verdict element ever
      AtomicLong fakeNanos = new AtomicLong(0);
      AtomicLong sleptMs = new AtomicLong(0);
      long t0 = System.nanoTime();
      String out =
          ResultPage.awaitVerdictText(
              page,
              Duration.ofMillis(1500),
              Duration.ofSeconds(120),
              fakeNanos::get,
              ms -> {
                sleptMs.addAndGet(ms);
                fakeNanos.addAndGet(ms * 1_000_000L);
              });
      long realMs = (System.nanoTime() - t0) / 1_000_000;
      assertEquals("", out, "timeout → blank (maps to Submission Failed)");
      assertEquals(120_000, sleptMs.get(), "fake clock advanced across the full window");
      assertTrue(realMs < 5_000, "no real 120 s wait: " + realMs + "ms");
    }
  }

  @ParameterizedTest
  @CsvSource({
    "Pending…,true",
    "Judging…,true",
    "Running…,true",
    "Compiling…,true",
    "Accepted,false",
    "Wrong Answer,false",
    "Submission Result: Time Limit Exceeded,false"
  })
  void inProgressClassifier(String text, boolean expected) {
    assertEquals(expected, ResultPage.isInProgress(text));
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-result-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
