package com.leetmd.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.core.model.RunState;
import com.leetmd.core.model.Verdict;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.run.RunSummary;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Report generation (TASKS P8-4): golden file + report↔manifest/journal consistency. */
class ReportGeneratorTest {

  private static final Path GOLDEN = Path.of("src/test/resources/fixtures/golden/report-basic.md");
  private static final Instant GENERATED = Instant.parse("2026-12-24T12:00:00Z");

  private static ProblemEntry entry(int idx, String slug, String title) {
    return new ProblemEntry(
        idx,
        title,
        slug,
        SlugResolver.Source.URL,
        "https://leetcode.com/problems/" + slug + "/",
        "java",
        "Java",
        "class Solution {}",
        "sha-" + slug,
        "Easy",
        "array",
        null,
        Map.of(),
        ProblemEntry.EntryStatus.OK);
  }

  private static Manifest manifest() {
    return new Manifest(
        "problems.md",
        Instant.parse("2026-02-01T09:30:00Z"),
        List.of(
            entry(0, "two-sum", "Two Sum"),
            entry(1, "valid-parentheses", "Valid Parentheses"),
            entry(2, "fizz-buzz", "Fizz Buzz")),
        List.of());
  }

  private static RunSummary summary() {
    return new RunSummary(
        "r-20261224-120000",
        RunSummary.RunOutcome.COMPLETED,
        List.of(
            new RunSummary.Item("two-sum", RunState.RESULT, Verdict.ACCEPTED, null),
            new RunSummary.Item(
                "valid-parentheses",
                RunState.SKIPPED,
                Verdict.COMPILATION_ERROR,
                "run reported Compilation Error — submit skipped by policy"),
            new RunSummary.Item(
                "fizz-buzz", RunState.INTERRUPTED, null, "submit outcome uncertain")),
        1,
        1,
        1,
        1,
        null);
  }

  private static SubmissionJournal journal() throws Exception {
    SubmissionJournal j =
        SubmissionJournal.openAt(
            Files.createTempDirectory("rep-journal").resolve("submissions.jsonl"));
    j.append(
        SubmissionJournal.JournalRecord.intent(
            "r-20261224-120000", "problems.md", "two-sum", "java", "sha-two-sum", 1));
    j.append(
        SubmissionJournal.JournalRecord.result(
            "r-20261224-120000",
            "problems.md",
            "two-sum",
            "java",
            "sha-two-sum",
            1,
            Verdict.ACCEPTED,
            8421L,
            null));
    // unrelated run's dangling intent — must NOT leak into this report's attention section
    j.append(
        SubmissionJournal.JournalRecord.intent(
            "r-other", "problems.md", "elsewhere", "java", "sha-x", 1));
    return j;
  }

  @Test
  void goldenReport() throws Exception {
    assertTrue(Files.isRegularFile(GOLDEN), "golden report must exist");
    String actual;
    try (SubmissionJournal j = journal()) {
      actual = ReportGenerator.renderAt(manifest(), summary(), RunConfig.defaults(), j, GENERATED);
    }
    assertEquals(Files.readString(GOLDEN, StandardCharsets.UTF_8), actual);
  }

  @Test
  void everyManifestEntryAppearsExactlyOnceInResultsTable() throws Exception {
    try (SubmissionJournal j = journal()) {
      String report =
          ReportGenerator.renderAt(manifest(), summary(), RunConfig.defaults(), j, GENERATED);
      Matcher m = Pattern.compile("(?m)^\\| (\\d+) \\| ([^|]+) \\| ([^|]+) \\|").matcher(report);
      int rows = 0;
      List<String> slugs = new java.util.ArrayList<>();
      while (m.find()) {
        rows++;
        slugs.add(m.group(3).trim());
      }
      assertEquals(3, rows, "one row per manifest entry");
      assertEquals(
          List.of("two-sum", "valid-parentheses", "fizz-buzz"),
          slugs,
          "document order, each exactly once");
      assertEquals(3, slugs.stream().distinct().count(), "no duplicate rows");
      // unprocessed-entry wording is NOT needed here (all three have items) — interrupted
      // entry still gets its row
      assertTrue(report.contains("submit outcome uncertain"));
      assertTrue(report.contains("## Interrupted / needs attention"));
      assertTrue(report.contains("`fizz-buzz`"));
      // other run's dangling intent must not appear; this run has none (two-sum resolved)
      assertTrue(!report.contains("elsewhere"), "report scoped to its own runId");
      assertTrue(
          !report.contains("has no RESULT (attempt"),
          "no dangling intents for this run → none listed");
    }
  }

  @Test
  void reportMatchesJournalVerdicts() throws Exception {
    try (SubmissionJournal j = journal()) {
      String report =
          ReportGenerator.renderAt(manifest(), summary(), RunConfig.defaults(), j, GENERATED);
      assertTrue(report.contains("| Accepted | 8421 ms |"), "duration+verdict come from journal");
      assertEquals(
          Verdict.ACCEPTED,
          j.readAll().stream()
              .filter(r -> r.slug().equals("two-sum"))
              .filter(r -> r.state() == com.leetmd.core.model.SubmissionState.RESULT)
              .findFirst()
              .orElseThrow()
              .verdict());
    }
  }

  @Test
  void writeCreatesNamedFile(@TempDir Path out) throws Exception {
    try (SubmissionJournal j = journal()) {
      Path file = ReportGenerator.write(manifest(), summary(), RunConfig.defaults(), j, out);
      assertEquals("leetmd-report-r-20261224-120000.md", file.getFileName().toString());
      assertTrue(Files.isRegularFile(file));
      String content = Files.readString(file, StandardCharsets.UTF_8);
      assertTrue(content.startsWith("# LeetMd run report — r-20261224-120000"));
      assertTrue(content.contains("## Settings used"));
      assertTrue(content.contains("| confirmationMode | BATCH |"));
      assertTrue(content.contains("## Skipped"));
      assertTrue(content.contains("run reported Compilation Error"));
      assertTrue(content.contains("## Diagnostics"));
    }
  }
}
