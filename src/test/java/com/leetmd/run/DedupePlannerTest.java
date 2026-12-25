package com.leetmd.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.PreviewRow;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import com.leetmd.core.parse.SlugResolver;
import com.leetmd.persist.SubmissionJournal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** In-run/cross-run dedupe preview (TASKS P8-3): hit, miss, expired window, preview overlay. */
class DedupePlannerTest {

  @TempDir Path dir;
  private SubmissionJournal journal;

  @BeforeEach
  void setUp() throws Exception {
    journal = SubmissionJournal.openAt(dir.resolve("submissions.jsonl"));
  }

  private static ProblemEntry entry(int idx, String slug, String sha) {
    return new ProblemEntry(
        idx,
        "T " + slug,
        slug,
        SlugResolver.Source.URL,
        "https://leetcode.com/problems/" + slug + "/",
        "java",
        "Java",
        "class Solution {}",
        sha,
        "Easy",
        null,
        null,
        Map.of(),
        ProblemEntry.EntryStatus.OK);
  }

  private static Manifest manifestOf(ProblemEntry... entries) {
    return new Manifest("problems.md", Instant.now(), List.of(entries), List.of());
  }

  private void seedAccepted(String slug, String sha, Instant ts) throws Exception {
    journal.append(
        new SubmissionJournal.JournalRecord(
            ts,
            "r-old",
            "problems.md",
            slug,
            "java",
            sha,
            1,
            SubmissionState.RESULT,
            Verdict.ACCEPTED,
            1000L,
            null));
  }

  @Test
  void hitInsideWindowIsPlannedAsSkip() throws Exception {
    Instant now = Instant.parse("2026-12-24T00:00:00Z");
    seedAccepted("two-sum", "sha-a", now.minusSeconds(5 * 86400));
    var plan = DedupePlanner.planSkips(manifestOf(entry(0, "two-sum", "sha-a")), journal, 30, now);
    assertEquals(1, plan.size());
    assertTrue(plan.get(0).contains("SKIPPED_ALREADY_ACCEPTED"));
    assertTrue(plan.get(0).contains("30"));
  }

  @Test
  void missByShaOrSlugIsNotPlanned() throws Exception {
    Instant now = Instant.parse("2026-12-24T00:00:00Z");
    seedAccepted("two-sum", "sha-a", now.minusSeconds(86400));
    // different code for the same problem → must NOT skip
    var plan1 =
        DedupePlanner.planSkips(manifestOf(entry(0, "two-sum", "sha-NEW")), journal, 30, now);
    assertTrue(plan1.isEmpty(), "different sha must not dedupe");
    // same code, different problem → must NOT skip
    var plan2 =
        DedupePlanner.planSkips(manifestOf(entry(0, "other-problem", "sha-a")), journal, 30, now);
    assertTrue(plan2.isEmpty(), "different slug must not dedupe");
    // never-accepted problem → no skip
    var plan3 = DedupePlanner.planSkips(manifestOf(entry(0, "fresh", "sha-f")), journal, 30, now);
    assertTrue(plan3.isEmpty());
  }

  @Test
  void expiredWindowIsNotSkipped() throws Exception {
    Instant now = Instant.parse("2026-12-24T00:00:00Z");
    seedAccepted("old-one", "sha-o", now.minusSeconds(31 * 86400)); // 31 days ago > 30 d
    var plan = DedupePlanner.planSkips(manifestOf(entry(0, "old-one", "sha-o")), journal, 30, now);
    assertTrue(plan.isEmpty(), "outside the 30-day window → submits again");
    // …and inside the window it would hit
    var plan2 = DedupePlanner.planSkips(manifestOf(entry(0, "old-one", "sha-o")), journal, 40, now);
    assertEquals(1, plan2.size(), "same record, wider window → hit");
  }

  @Test
  void zeroWindowDisablesCrossRunDedupe() throws Exception {
    Instant now = Instant.parse("2026-12-24T00:00:00Z");
    seedAccepted("two-sum", "sha-a", now);
    var plan = DedupePlanner.planSkips(manifestOf(entry(0, "two-sum", "sha-a")), journal, 0, now);
    assertTrue(plan.isEmpty());
  }

  @Test
  void previewShowsDecisionBeforeTheGate() throws Exception {
    Instant now = Instant.now();
    seedAccepted("two-sum", "sha-a", now.minusSeconds(3600));
    Manifest m = manifestOf(entry(0, "two-sum", "sha-a"), entry(1, "fresh", "sha-f"));
    var plan = DedupePlanner.planSkips(m, journal, 30, now);

    List<PreviewRow> rows = PreviewRow.rowsFrom(m, plan);
    assertEquals(2, rows.size());
    assertEquals(
        "SKIPPED_ALREADY_ACCEPTED (journal, last 30 days)",
        rows.get(0).status(),
        "visible in the preview BEFORE any confirmation gate");
    assertEquals("Ready", rows.get(1).status(), "fresh entry unaffected");
    // without the overlay nothing changes (backward compatible)
    assertEquals("Ready", PreviewRow.rowsFrom(m).get(0).status());
  }

  @Test
  void nonOkEntriesNeverPlanned() throws Exception {
    Instant now = Instant.now();
    seedAccepted("dup", "sha-d", now.minusSeconds(10));
    ProblemEntry dup =
        new ProblemEntry(
            0,
            "T",
            "dup",
            SlugResolver.Source.URL,
            "https://leetcode.com/problems/dup/",
            "java",
            "Java",
            "c",
            "sha-d",
            "Easy",
            null,
            null,
            Map.of(),
            ProblemEntry.EntryStatus.SKIPPED_DUPLICATE);
    var plan = DedupePlanner.planSkips(manifestOf(dup), journal, 30, now);
    assertTrue(plan.isEmpty(), "validation-skipped entries are not re-planned");
    assertFalse(plan.containsKey(0));
  }
}
