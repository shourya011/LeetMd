package com.leetmd.automation.pages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.error.PageInteractionException;
import com.leetmd.support.FixtureServer;
import com.microsoft.playwright.Page;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Language selection and code insertion with round-trip verification (TASKS P5-2, ADR-010). */
class EditorPageTest {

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
  void selectsLanguageAndVerifiesIndicator() throws Exception {
    try (var session = newSession()) {
      Page page = openProblem(session);
      EditorPage.selectLanguage(page, "Python3", TIMEOUT);
      assertTrue(
          page.locator("#lang-label").innerText().contains("Python3"),
          "indicator shows the selection");
    }
  }

  @Test
  void selectingUnknownLanguageFailsLoudly() throws Exception {
    try (var session = newSession()) {
      Page page = openProblem(session);
      var ex =
          assertThrows(
              PageInteractionException.class,
              () -> EditorPage.selectLanguage(page, "Perl", TIMEOUT));
      assertTrue(ex.getMessage().contains("Perl"), ex.getMessage());
    }
  }

  @Test
  void selectsEveryRegistryLanguageLabel() throws Exception {
    try (var session = newSession()) {
      Page page = openProblem(session);
      var labels =
          com.leetmd.core.parse.LanguageRegistry.all().stream()
              .map(com.leetmd.core.parse.LanguageRegistry.Lang::leetCodeLabel)
              .toList();
      org.junit.jupiter.api.Assertions.assertEquals(15, labels.size(), "full registry");
      for (String label : labels) {
        EditorPage.selectLanguage(page, label, TIMEOUT);
        org.junit.jupiter.api.Assertions.assertEquals(
            label, page.locator("#lang-label").innerText(), "selected " + label);
      }
    }
  }

  @Test
  void retriesOnceWhenFirstDropdownOpenIsMissed() throws Exception {
    try (var session = newSession()) {
      // fixture swallows the first dropdown click (?langretry=1) → first attempt fails,
      // the automatic retry must succeed and be visible in the open counter.
      Page page = openProblem(session, "/problem.html?slug=two-sum&langretry=1");
      EditorPage.selectLanguage(page, "Go", TIMEOUT);
      assertEquals("Go", page.locator("#lang-label").innerText());
      assertEquals("2", page.getAttribute("#lang", "data-opens"), "exactly two attempts");
    }
  }

  @Test
  void selectsLanguageWhenDropdownHasNoKnownSelector() throws Exception {
    // Regression (live two-sum run: "Language dropdown not found"): no LANG_DROPDOWN candidate
    // matches; the selector is a plain button showing the current language (Python3).
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/lang-fallback.html"));
      EditorPage.selectLanguage(page, "Java", TIMEOUT);
      assertEquals("Java", page.locator("#langbtn").innerText());
    }
  }

  @Test
  void selectsLanguageWhenIndicatorIsComboboxInputValue() throws Exception {
    // Regression (live run: "Language indicator did not show Java after selection"): the
    // selector is a combobox whose <input> value — not innerText — shows the language.
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/lang-combobox.html"));
      EditorPage.selectLanguage(page, "Java", TIMEOUT);
      assertEquals("Java", page.locator("#langinput").inputValue());
    }
  }

  @Test
  void monacoModelReadBackRoundTrips() throws Exception {
    // Regression (live run: insert typed into the default Monaco template, read-back 1922 vs
    // 540 chars): read-back must come from the Monaco model, not DOM text.
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/monaco-fake.html"));
      assertEquals("TEMPLATE", EditorPage.readCode(page, TIMEOUT), "reads the model, not the DOM");
      String code = "class Solution {}";
      EditorPage.InsertMethod method = EditorPage.insertCode(page, code, TIMEOUT);
      assertEquals(
          EditorPage.InsertMethod.MONACO_API, method, "model setValue is the first rung on Monaco");
      assertEquals(code, EditorPage.readCode(page, TIMEOUT));
    }
  }

  @Test
  void fallsThroughToPasteEventWhenClipboardPasteLandsNowhere() throws Exception {
    // Regression for the live macOS run r-20261225-204341-482: "Code insert via CLIPBOARD did
    // not round-trip (read back 0 chars, expected 540)". The clipboard paste cleared the editor
    // and pasted into the void, and the old ladder threw immediately instead of trying the next
    // rung. In this fixture the Monaco model's setValue is a no-op and a trusted keyboard paste
    // never reaches the model, so MONACO_API/FILL/CLIPBOARD must each fail read-back and the
    // synthetic ClipboardEvent rung must win — a failed rung must never abort the whole insert.
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/monaco-paste-fake.html"));
      assertEquals("TEMPLATE", EditorPage.readCode(page, TIMEOUT), "reads the model, not the DOM");
      String code =
          "class Solution {\n"
              + "    public int[] twoSum(int[] nums, int target) {\n"
              + "        return new int[]{0, 1};\n"
              + "    }\n"
              + "}\n";
      EditorPage.InsertMethod method = EditorPage.insertCode(page, code, TIMEOUT);
      assertEquals(
          EditorPage.InsertMethod.PASTE_EVENT,
          method,
          "insert must fall through failed rungs to the paste-event rung");
      assertEquals(code, EditorPage.readCode(page, TIMEOUT), "exact round-trip via paste event");
    }
  }

  @Test
  void truncatedContentIsDetectedAsMismatch() throws Exception {
    try (var session = newSession()) {
      // fixture halves the editor content on every input (?truncate=1) → round-trip fails
      Page page = openProblem(session, "/problem.html?slug=two-sum&truncate=1");
      var ex =
          assertThrows(
              PageInteractionException.class,
              () -> EditorPage.insertCode(page, "class Solution { /* keep me */ }", TIMEOUT));
      assertTrue(ex.getMessage().contains("round-trip"), ex.getMessage());
      assertTrue(
          ex.getMessage().contains("do-not-submit") || ex.getMessage().contains("Refusing"),
          "error states the do-not-submit stance");
    }
  }

  @Test
  void unicodeAndIndentationSurviveInsertion() throws Exception {
    try (var session = newSession()) {
      Page page = openProblem(session);
      String code =
          "class Solution {\n"
              + "\t// 中文注释 — ünïcödé ✓\n"
              + "\t/* emoji: 🎉 */\n"
              + "\tint 你好 = 1;\n"
              + "}\n";
      EditorPage.insertCode(page, code, TIMEOUT);
      assertEquals(code, EditorPage.readCode(page, TIMEOUT), "byte-exact round-trip");
    }
  }

  @Test
  void insertsCodeAndRoundTrips() throws Exception {
    try (var session = newSession()) {
      Page page = openProblem(session);
      String code =
          """
          class Solution {
              public int[] twoSum(int[] nums, int target) {
                  return new int[]{0, 1};
              }
          }
          """;
      EditorPage.InsertMethod method = EditorPage.insertCode(page, code, TIMEOUT);
      assertEquals(EditorPage.InsertMethod.FILL, method, "fixture editor is a textarea");
      assertEquals(code, EditorPage.readCode(page, TIMEOUT), "exact round-trip");
    }
  }

  @Test
  void readCodeReturnsEmptyOnFreshEditor() throws Exception {
    try (var session = newSession()) {
      Page page = openProblem(session);
      assertEquals("", EditorPage.readCode(page, TIMEOUT));
    }
  }

  @Test
  void missingEditorThrowsWithSelectorList() throws Exception {
    try (var session = newSession()) {
      Page page = session.page();
      page.navigate(server.uri("/404.html")); // no editor at all
      var ex =
          assertThrows(
              PageInteractionException.class,
              () -> EditorPage.insertCode(page, "x", Duration.ofMillis(500)));
      assertTrue(ex.getMessage().contains("Code editor"), ex.getMessage());
      assertTrue(ex.getMessage().contains("data-e2e"), "lists tried selectors");
    }
  }

  private Page openProblem(com.leetmd.automation.session.BrowserSession session) throws Exception {
    return openProblem(session, "/problem.html?slug=two-sum");
  }

  private Page openProblem(com.leetmd.automation.session.BrowserSession session, String path)
      throws Exception {
    Page page = session.page();
    ProblemPage.open(page, server.uri(path), TIMEOUT);
    return page;
  }

  private static com.leetmd.automation.session.BrowserSession newSession() throws Exception {
    Path profile = com.leetmd.support.TestProfiles.create("leetmd-editor-profile");
    var s =
        new com.leetmd.automation.session.BrowserSession(
            new com.leetmd.automation.session.BrowserSession.LaunchSpec(profile, "chromium", true));
    s.launch();
    return s;
  }
}
