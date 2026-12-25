package com.leetmd.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Settings;
import com.leetmd.core.model.Verdict;
import com.leetmd.core.parse.MarkdownParser;
import com.leetmd.core.parse.MarkdownParser.ParseResult;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.persist.ReportGenerator;
import com.leetmd.persist.SettingsStore;
import com.leetmd.persist.SubmissionJournal;
import com.leetmd.run.RunSummary;
import com.leetmd.ui.LoadPreview;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Security test pack (TASKS P10-3): size caps, hostile input resilience, secret-shape sweep over
 * every output file, and the architectural boundaries (A6 no HTTP, no-Swing outside ui/app).
 */
class SecurityPackTest {

  private static final Path MAIN_SOURCES = Path.of("src/main/java");

  @TempDir Path tmp;

  @Test
  void fileLargerThanTheCapIsRejectedWithASizeDiagnostic() throws Exception {
    Path huge = tmp.resolve("huge.md");
    byte[] chunk = new byte[1024 * 1024];
    java.util.Arrays.fill(chunk, (byte) 'a');
    try (var out = Files.newOutputStream(huge)) {
      out.write(chunk);
      out.write(chunk);
    }
    try (var out = Files.newOutputStream(huge, java.nio.file.StandardOpenOption.APPEND)) {
      out.write(chunk);
      out.write(chunk);
      out.write(chunk);
      out.write('a');
    }
    assertTrue(Files.size(huge) > MarkdownParser.MAX_FILE_BYTES);

    ParseResult result = assertDoesNotThrow(() -> new MarkdownParser().parseFile(huge));
    assertTrue(
        result.diagnostics().stream().anyMatch(d -> "E_TOO_LARGE".equals(d.code())),
        "oversized file must be flagged, not parsed: " + result.diagnostics());
  }

  @Test
  void moreThanMaxProblemsIsFlaggedNotSilentlyTrusted() throws Exception {
    Path many = tmp.resolve("many.md");
    StringBuilder doc = new StringBuilder();
    for (int i = 0; i <= MarkdownParser.MAX_PROBLEMS; i++) {
      doc.append("# Problem ")
          .append(i)
          .append("\n\nProblem URL: https://leetcode.com/problems/p")
          .append(i)
          .append("/\n\n```java\nclass Solution {}\n```\n\n");
    }
    Files.writeString(many, doc.toString());

    ParseResult result = assertDoesNotThrow(() -> new MarkdownParser().parseFile(many));
    assertTrue(
        result.diagnostics().stream().anyMatch(d -> "E_TOO_MANY_PROBLEMS".equals(d.code())),
        "problem-count cap must fire: " + result.diagnostics());
  }

  @Test
  void controlCharactersNeverCrashParseOrPreview() throws Exception {
    Path hostile = tmp.resolve("control.md");
    String code = "class Solution { /*" + (char) 1 + (char) 2 + (char) 7 + " */ }";
    Files.writeString(
        hostile,
        "# Control\n\nProblem URL: https://leetcode.com/problems/control/\n\n"
            + "```java\n"
            + code
            + "\n```\n",
        java.nio.charset.StandardCharsets.UTF_8);

    assertDoesNotThrow(() -> new MarkdownParser().parseFile(hostile));
    LoadPreview.Result preview = assertDoesNotThrow(() -> LoadPreview.load(hostile));
    assertTrue(preview.loaded());
  }

  @Test
  void htmlAndMarkdownInjectionFlowAsPlainTextNeverAsMarkup() throws Exception {
    Path injected = tmp.resolve("inject.md");
    Files.writeString(
        injected,
        "# <script>alert('x')</script>\n\n"
            + "Problem URL: https://leetcode.com/problems/inject/\n\n"
            + "<!-- injected comment with <img src=x onerror=alert(1)> -->\n\n"
            + "```java\nclass Solution { String s = \"<script>\"; }\n```\n");

    LoadPreview.Result preview = assertDoesNotThrow(() -> LoadPreview.load(injected));
    assertTrue(preview.loaded());
    String viewSource = Files.readString(Path.of("src/main/java/com/leetmd/ui/ReportView.java"));
    assertTrue(viewSource.contains("JTextArea"), "report must render in a plain text area");
    assertFalse(viewSource.contains("JEditorPane"), "no HTML pane in the report view");
    assertFalse(viewSource.contains("text/html"), "no HTML content type anywhere in the view");
  }

  @Test
  void outputFileSweepFindsNoSecretShapesAfterAFixtureRun() throws Exception {
    Path journalPath = tmp.resolve("submissions.jsonl");
    try (SubmissionJournal j = SubmissionJournal.openAt(journalPath)) {
      j.append(
          SubmissionJournal.JournalRecord.intent(
              "r-sec", "problems.md", "two-sum", "java", "sha-x", 1));
      j.append(
          SubmissionJournal.JournalRecord.result(
              "r-sec", "problems.md", "two-sum", "java", "sha-x", 1, Verdict.ACCEPTED, 1000, null));
    }

    ProblemEntry entry =
        new ProblemEntry(
            0,
            "Two Sum",
            "two-sum",
            SlugResolver.Source.URL,
            "https://leetcode.com/problems/two-sum/",
            "java",
            "Java",
            "class Solution {}",
            "sha-x",
            "Easy",
            "array",
            null,
            Map.of(),
            ProblemEntry.EntryStatus.OK);
    var manifest =
        new com.leetmd.core.model.Manifest(
            "problems.md", Instant.parse("2026-12-24T00:00:00Z"), List.of(entry), List.of());
    var summary =
        new RunSummary(
            "r-sec",
            RunSummary.RunOutcome.COMPLETED,
            List.of(new RunSummary.Item("two-sum", RunState.RESULT, Verdict.ACCEPTED, null)),
            1,
            1,
            0,
            0,
            null);
    Path reportFile;
    try (SubmissionJournal j = SubmissionJournal.openAt(journalPath)) {
      reportFile =
          ReportGenerator.write(manifest, summary, RunConfig.defaults(), j, tmp.resolve("reports"));
    }
    new SettingsStore(tmp.resolve("data")).save(Settings.defaults());
    Path settingsFile = tmp.resolve("data").resolve("settings.json");

    String[] forbidden = {
      "leetcode_session", "set-cookie", "authorization:", "password", "passwd", "secret=", "bearer "
    };
    for (Path file : List.of(journalPath, reportFile, settingsFile)) {
      assertTrue(Files.isRegularFile(file), "expected output file: " + file);
      String content =
          Files.readString(file, java.nio.charset.StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
      for (String shape : forbidden) {
        assertFalse(
            content.contains(shape), "secret-shaped text '" + shape + "' leaked into " + file);
      }
    }
  }

  @Test
  void mainCodeContainsNoHttpClientOrUrlOpenConnection() throws Exception {
    String[] markers = {
      "java.net.http",
      "HttpURLConnection",
      "okhttp",
      "URLConnection",
      "openConnection",
      "org.apache.hc"
    };
    List<String> violations = new java.util.ArrayList<>();
    try (var files = Files.walk(MAIN_SOURCES)) {
      files
          .filter(p -> p.toString().endsWith(".java"))
          .forEach(
              p -> {
                try {
                  String src = Files.readString(p);
                  for (String marker : markers) {
                    if (src.contains(marker)) {
                      violations.add(p + " -> " + marker);
                    }
                  }
                } catch (java.io.IOException e) {
                  violations.add(p + " -> unreadable: " + e.getMessage());
                }
              });
    }
    assertTrue(violations.isEmpty(), "A6 boundary (no direct HTTP): " + violations);
  }

  @Test
  void swingStaysOutOfCoreRunPersistAutomationAndUtil() throws Exception {
    Path[] protectedRoots = {
      MAIN_SOURCES.resolve("com/leetmd/core"),
      MAIN_SOURCES.resolve("com/leetmd/run"),
      MAIN_SOURCES.resolve("com/leetmd/persist"),
      MAIN_SOURCES.resolve("com/leetmd/automation"),
      MAIN_SOURCES.resolve("com/leetmd/util")
    };
    List<String> violations = new java.util.ArrayList<>();
    for (Path root : protectedRoots) {
      try (var files = Files.walk(root)) {
        files
            .filter(p -> p.toString().endsWith(".java"))
            .forEach(
                p -> {
                  try {
                    String src = Files.readString(p);
                    if (src.contains("javax.swing") || src.contains("java.awt")) {
                      violations.add(p.toString());
                    }
                  } catch (java.io.IOException e) {
                    violations.add(p + " -> unreadable");
                  }
                });
      }
    }
    assertTrue(violations.isEmpty(), "Swing/AWT leaked outside ui+app: " + violations);
  }
}
