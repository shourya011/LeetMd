package com.leetmd.run;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.persist.SubmissionJournal;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pre-run dedupe preview (TASKS P8-3, §8.2 cross-run rule): which entries WILL be skipped as
 * already-accepted, computed from the local journal only (OQ-5: journal-only is the agreed MVP
 * scope). The preview runs BEFORE any confirmation gate so the user sees the final plan; the
 * orchestrator enforces the same rule again at run time.
 */
public final class DedupePlanner {

  private DedupePlanner() {}

  /**
   * @return entry index → reason for every OK entry whose (slug, codeSha256) already has an
   *     Accepted journal record within the window
   */
  public static Map<Integer, String> planSkips(
      Manifest manifest, SubmissionJournal journal, int windowDays, Instant now)
      throws IOException {
    Map<Integer, String> out = new LinkedHashMap<>();
    if (windowDays <= 0) {
      return out;
    }
    Instant since = now.minusSeconds(windowDays * 86400L);
    for (ProblemEntry e : manifest.entries()) {
      if (e.status() != ProblemEntry.EntryStatus.OK || e.slug() == null || e.codeSha256() == null) {
        continue;
      }
      boolean prior =
          journal.acceptedWithin(e.slug(), since).stream()
              .anyMatch(r -> e.codeSha256().equals(r.codeSha256()));
      if (prior) {
        out.put(e.index(), "SKIPPED_ALREADY_ACCEPTED (journal, last " + windowDays + " days)");
      }
    }
    return out;
  }
}
