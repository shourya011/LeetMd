package com.leetmd.run;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.SubmissionState;
import com.leetmd.core.model.Verdict;
import com.leetmd.persist.SubmissionJournal;
import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * Interrupted-run resolution flow (TASKS P8-2, FR-15). A dangling intent is only ever resolved by
 * an EXPLICIT user decision:
 *
 * <ul>
 *   <li>{@link #markResolved} — the user confirmed (after verifying on-site or via the read-only
 *       check) that the submission landed; appends a resolving RESULT with a note — the pairing
 *       invariant is restored, nothing is re-submitted.
 *   <li>{@link #resubmitPlan} — the user chose to submit again; returns a single-problem Manifest
 *       that is fed back into a NORMAL run, so it re-enters the batch/per-problem gates, rate
 *       limiter, and journal write-ahead. There is deliberately no shortcut path that submits
 *       directly.
 * </ul>
 *
 * The read-only check itself lives in {@code automation.pages.SubmissionsPage} (never clicks
 * Submit); this class contains only the decision plumbing, which stays browser-free.
 */
public final class RecoveryFlow {

  private RecoveryFlow() {}

  /** The user's explicit decision for one interrupted item (audited by the caller/UI). */
  public record Decision(
      SubmissionJournal.JournalRecord intent, ResolutionKind kind, Verdict verdict, String note) {

    public enum ResolutionKind {
      MARK_RESOLVED,
      RE_SUBMIT
    }
  }

  /**
   * Applies a MARK_RESOLVED decision: appends the RESULT that closes the dangling intent.
   *
   * @param observedVerdict what the user/read-only check observed (UNKNOWN_ERROR when the user only
   *     confirmed "it is handled" without a verdict)
   * @param confirmation free-text reason recorded in the note (required — non-blank)
   */
  public static void markResolved(
      SubmissionJournal journal,
      SubmissionJournal.JournalRecord intent,
      Verdict observedVerdict,
      String confirmation)
      throws IOException {
    if (intent.state() != SubmissionState.INTENT_RECORDED) {
      throw new IllegalArgumentException("only INTENT_RECORDED records can be resolved");
    }
    if (confirmation == null || confirmation.isBlank()) {
      throw new IllegalArgumentException(
          "explicit user confirmation text is required to resolve an interrupted submission");
    }
    journal.append(
        SubmissionJournal.JournalRecord.result(
            intent.runId(),
            intent.sourceFile(),
            intent.slug(),
            intent.lang(),
            intent.codeSha256(),
            intent.attempt(),
            observedVerdict,
            0,
            "resolved-by-user: " + confirmation.trim()));
  }

  /**
   * Builds the single-problem plan for a RE_SUBMIT decision. The caller runs it through a fresh
   * {@link RunOrchestrator} — full gates, rate limits, and write-ahead apply unchanged.
   */
  public static Manifest resubmitPlan(Manifest original, String slug) {
    ProblemEntry entry =
        original.entries().stream()
            .filter(e -> slug.equals(e.slug()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("no entry for slug " + slug));
    if (entry.status() != ProblemEntry.EntryStatus.OK) {
      throw new IllegalArgumentException(
          "entry "
              + slug
              + " is "
              + entry.status()
              + " — fix the source file instead of resubmitting");
    }
    return new Manifest(
        original.sourceFile(), Instant.now(), List.of(entry), original.diagnostics());
  }

  /** UI-facing description of the offered actions (keeps the enum ↔ label mapping in one place). */
  public static String describe(SubmissionJournal.ResolutionAction action) {
    return switch (action) {
      case VERIFY_ON_SITE ->
          "Open the problem's submissions page and check whether the submission landed";
      case CHECK_READ_ONLY ->
          "Let LeetMd read the recent submissions list (read-only, never clicks Submit)";
      case MARK_RESOLVED ->
          "Confirm it is handled — records your decision in the journal, no new submission";
      case RE_SUBMIT -> "Submit this problem again through the full confirmation flow";
    };
  }
}
