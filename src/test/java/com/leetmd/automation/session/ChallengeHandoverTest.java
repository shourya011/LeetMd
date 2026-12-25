package com.leetmd.automation.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.automation.pages.ProblemPage;
import com.leetmd.core.error.ChallengeDetectedException;
import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Challenge handover (TASKS P5-4): pause on detection, wait for the human, resume — with
 * architectural proof that automation never interacts with the challenge itself (ADR-018).
 */
class ChallengeHandoverTest {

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
  void challengePageStopsOpenWithoutAnyClick() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      assertThrows(
          ChallengeDetectedException.class,
          () -> ProblemPage.open(page, server.uri("/challenge.html"), TIMEOUT));
      // the fixture counts every click document-wide — automation must have clicked nothing
      String clicks = page.getAttribute("#click-count", "data-clicks");
      assertEquals("0", clicks, "zero clicks on a challenge page (ADR-018)");
    }
  }

  @Test
  void waitsForHumanThenResumes() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/challenge.html"));
      assertEquals(AuthState.CHALLENGE_SUSPECTED, AuthManager.detect(page), "starts challenged");
      Thread bg =
          new Thread(
              () -> {
                try {
                  Thread.sleep(600);
                  // human "solves" it by navigating back to the normal problem page
                  page.navigate(server.uri("/problem.html?slug=two-sum"));
                } catch (Exception ignored) {
                  // observed by the await result
                }
              });
      bg.start();
      assertTrue(
          ChallengeHandover.awaitCleared(page, Duration.ofSeconds(20), Duration.ofMillis(150)),
          "cleared after human action");
      bg.join();
      assertEquals(AuthState.ANONYMOUS, AuthManager.detect(page), "normal page, no cookie yet");
    }
  }

  @Test
  void timesOutWhenHumanDoesNotClear() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/challenge.html"));
      long t0 = System.nanoTime();
      boolean cleared =
          ChallengeHandover.awaitCleared(page, Duration.ofMillis(600), Duration.ofMillis(150));
      long elapsedMs = (System.nanoTime() - t0) / 1_000_000;
      assertFalse(cleared, "still challenged");
      assertTrue(elapsedMs >= 550, "bounded wait: " + elapsedMs + "ms");
      assertEquals("0", page.getAttribute("#click-count", "data-clicks"), "still zero clicks");
    }
  }

  /**
   * Architectural audit: {@link Selectors#CHALLENGE} may only be referenced by passive detection
   * code (AuthManager, ProblemPage gate, Selectors itself, PageSupport tests) — never by any
   * component that performs clicks/typing. If someone wires a click against the challenge
   * selectors, this test fails.
   */
  @Test
  void challengeSelectorsOnlyUsedInPassiveDetectionFiles() throws IOException {
    Path mainRoot = Path.of("src/main/java/com/leetmd");
    List<String> allowed =
        List.of(
            "automation/pages/Selectors.java",
            "automation/session/AuthManager.java",
            "automation/pages/PageSupport.java",
            "automation/pages/ProblemPage.java", // passive pre-title challenge gate
            "automation/pages/SubmissionsPage.java"); // passive abort-on-challenge gate
    try (Stream<Path> files = Files.walk(mainRoot)) {
      files
          .filter(p -> p.toString().endsWith(".java"))
          .forEach(
              file -> {
                try {
                  String src = Files.readString(file);
                  if (!src.contains("Selectors.CHALLENGE")) {
                    return;
                  }
                  String rel = mainRoot.relativize(file).toString().replace('\\', '/');
                  assertTrue(
                      allowed.stream().anyMatch(rel::endsWith),
                      rel
                          + " references Selectors.CHALLENGE — only passive detection files "
                          + "are allowed (no click/typing paths, ADR-018)");
                  // allowed files must never combine the challenge selectors with an action
                  assertFalse(
                      src.contains("CHALLENGE") && containsClickOnChallenge(src),
                      rel + " must not click/press/fill challenge selectors");
                } catch (IOException e) {
                  throw new RuntimeException(e);
                }
              });
    }
  }

  private static boolean containsClickOnChallenge(String src) {
    // crude but effective: any action call mentioning the challenge list by name
    return src.matches(
        "(?s).*(?:CHALLENGE[^;]{0,200}?\\.(?:click|press|fill|type|check))"
            + "|(?s).*(?:click|press|fill|type)[^;]{0,200}?CHALLENGE.*");
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-challenge-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
