package com.leetmd.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Journal schema freeze (TASKS P8-1): version field, golden-file shape, corrupted-tail tolerance
 * (skip + warn, never crash), recovery actions.
 */
class JournalSchemaTest {

  private static final Path GOLDEN =
      Path.of("src/test/resources/fixtures/golden/submissions-v1.jsonl");

  private static SubmissionJournal.JournalRecord intent() {
    return new SubmissionJournal.JournalRecord(
        Instant.parse("2026-12-24T10:00:00Z"),
        "r-20261224-100000",
        "problems.md",
        "two-sum",
        "java",
        "ab12",
        1,
        SubmissionState.INTENT_RECORDED,
        null,
        null,
        null);
  }

  private static SubmissionJournal.JournalRecord result() {
    return new SubmissionJournal.JournalRecord(
        Instant.parse("2026-12-24T10:00:29Z"),
        "r-20261224-100000",
        "problems.md",
        "two-sum",
        "java",
        "ab12",
        1,
        SubmissionState.RESULT,
        Verdict.ACCEPTED,
        8421L,
        null);
  }

  @Test
  void goldenFileMatchesSerializedShape() throws Exception {
    assertTrue(Files.isRegularFile(GOLDEN), "golden fixture must exist: " + GOLDEN);
    String golden = Files.readString(GOLDEN, StandardCharsets.UTF_8);
    String actual =
        SubmissionJournal.toJson(intent()) + "\n" + SubmissionJournal.toJson(result()) + "\n";
    assertEquals(golden, actual, "journal line shape is frozen (schema v1)");
  }

  @Test
  void everyWrittenLineCarriesSchemaVersion() {
    String line = SubmissionJournal.toJson(intent());
    assertTrue(line.contains("\"v\":1"), "schema version field present: " + line);
    assertTrue(SubmissionJournal.toJson(result()).contains("\"v\":1"));
    assertEquals(1, SubmissionJournal.SCHEMA_VERSION);
  }

  @Test
  void goldenLinesRoundTrip() throws Exception {
    for (String line : Files.readAllLines(GOLDEN, StandardCharsets.UTF_8)) {
      if (line.isBlank()) {
        continue;
      }
      SubmissionJournal.JournalRecord r = SubmissionJournal.fromJson(line);
      assertEquals(line, SubmissionJournal.toJson(r), "round-trip stable");
    }
  }

  @Test
  void corruptedTailIsSkippedNotFatal(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("j.jsonl");
    Files.writeString(
        f,
        SubmissionJournal.toJson(intent())
            + "\n"
            + SubmissionJournal.toJson(result())
            + "\n"
            + "{\"v\":1,\"ts\":\"2026-12-24T10:00:4", // torn mid-write
        StandardCharsets.UTF_8);
    try (SubmissionJournal j = SubmissionJournal.openAt(f)) {
      List<SubmissionJournal.JournalRecord> all = j.readAll();
      assertEquals(2, all.size(), "intact records survive a torn tail");
      assertTrue(j.scan().danglingIntents().isEmpty());
    }
  }

  @Test
  void futureSchemaLineIsSkippedNotFatal(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("j2.jsonl");
    Files.writeString(
        f,
        SubmissionJournal.toJson(intent())
            + "\n"
            + "{\"v\":99,\"ts\":\"2030-01-01T00:00:00Z\",\"runId\":\"future\",\"slug\":\"x\","
            + "\"attempt\":1,\"state\":\"RESULT\",\"verdict\":\"ACCEPTED\"}\n",
        StandardCharsets.UTF_8);
    try (SubmissionJournal j = SubmissionJournal.openAt(f)) {
      List<SubmissionJournal.JournalRecord> all = j.readAll();
      assertEquals(1, all.size(), "v99 line skipped, v1 line kept");
      assertEquals("two-sum", all.get(0).slug());
    }
  }

  @Test
  void recoveryOffersAllResolutionActions(@TempDir Path dir) throws Exception {
    Path f = dir.resolve("j3.jsonl");
    try (SubmissionJournal j = SubmissionJournal.openAt(f)) {
      j.append(intent());
      SubmissionJournal.Recovery rec = j.scan();
      assertEquals(1, rec.interrupted().size());
      SubmissionJournal.InterruptedItem item = rec.interrupted().get(0);
      assertEquals(
          List.of(
              SubmissionJournal.ResolutionAction.VERIFY_ON_SITE,
              SubmissionJournal.ResolutionAction.CHECK_READ_ONLY,
              SubmissionJournal.ResolutionAction.MARK_RESOLVED,
              SubmissionJournal.ResolutionAction.RE_SUBMIT),
          item.actions(),
          "all four actions offered (P8-1)");
      assertEquals(1, rec.danglingIntents().size(), "compat accessor works");
    }
  }
}
