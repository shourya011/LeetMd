package com.leetmd.persist;

import com.leetmd.app.AppInfo;
import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.core.model.RunConfig;
import com.leetmd.run.RunSummary;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Final Markdown report (ARCHITECTURE §10.2): run metadata, settings used, per-problem table,
 * skipped items, diagnostics, and an explicit interrupted/needs-attention section. Pure string
 * rendering from manifest + summary + journal — no browser, no side effects except the write.
 */
public final class ReportGenerator {

  private ReportGenerator() {}

  /**
   * Renders the report. Every manifest entry appears EXACTLY once in the results table (P8-4
   * consistency contract); entries the run never reached are marked "not attempted".
   */
  public static String render(
      Manifest manifest, RunSummary summary, RunConfig config, SubmissionJournal journal)
      throws IOException {
    return renderAt(manifest, summary, config, journal, Instant.now());
  }

  /** Deterministic variant (fixed generation timestamp) for golden tests. */
  public static String renderAt(
      Manifest manifest,
      RunSummary summary,
      RunConfig config,
      SubmissionJournal journal,
      Instant generatedAt)
      throws IOException {
    StringBuilder md = new StringBuilder();
    md.append("# LeetMd run report — ").append(summary.runId()).append("\n\n");
    md.append("- **LeetMd:** ").append(AppInfo.displayName()).append('\n');
    md.append("- **Source file:** ").append(manifest.sourceFile()).append('\n');
    md.append("- **Generated:** ").append(generatedAt).append('\n');
    md.append("- **Outcome:** `").append(summary.outcome()).append('`');
    if (summary.message() != null && !summary.message().isBlank()) {
      md.append(" — ").append(summary.message());
    }
    md.append('\n');
    md.append("- **Submitted:** ")
        .append(summary.submitted())
        .append(" · **Accepted:** ")
        .append(summary.accepted())
        .append(" · **Skipped:** ")
        .append(summary.skipped())
        .append(" · **Interrupted:** ")
        .append(summary.interrupted())
        .append('\n');

    md.append("\n## Settings used\n\n");
    md.append("| Setting | Value |\n|---|---|\n");
    md.append("| runBeforeSubmit | ").append(config.runBeforeSubmit()).append(" |\n");
    md.append("| confirmationMode | ").append(config.confirmationMode()).append(" |\n");
    md.append("| minDelaySeconds | ").append(config.minDelaySeconds()).append(" |\n");
    md.append("| maxPerRun | ").append(config.maxPerRun()).append(" |\n");
    md.append("| maxConsecutiveFailures | ").append(config.maxConsecutiveFailures()).append(" |\n");
    md.append("| verdictTimeoutSeconds | ").append(config.verdictTimeoutSeconds()).append(" |\n");
    md.append("| dedupeWindowDays | ").append(config.dedupeWindowDays()).append(" |\n");

    // journal lookups for this run
    List<SubmissionJournal.JournalRecord> records = journal == null ? List.of() : journal.readAll();
    List<SubmissionJournal.JournalRecord> intents =
        records.stream()
            .filter(r -> summary.runId().equals(r.runId()))
            .filter(r -> r.state() == com.leetmd.core.model.SubmissionState.INTENT_RECORDED)
            .toList();
    List<SubmissionJournal.JournalRecord> results =
        records.stream()
            .filter(r -> summary.runId().equals(r.runId()))
            .filter(r -> r.state() == com.leetmd.core.model.SubmissionState.RESULT)
            .toList();

    md.append("\n## Results\n\n");
    md.append("| # | Title | Slug | Language | Verdict | Duration | Attempts | Notes |\n");
    md.append("|---:|---|---|---|---|---:|---:|---|\n");

    Set<String> consumed = new HashSet<>();
    for (ProblemEntry e : manifest.entries()) {
      RunSummary.Item item = null;
      for (RunSummary.Item candidate : summary.items()) {
        if (candidate.slug().equals(e.slug())
            && consumed.add(
                e.slug()
                    + "@"
                    + candidate.state()
                    + "@"
                    + (candidate.note() == null ? "" : candidate.note()))) {
          item = candidate;
          break;
        }
      }
      String verdict;
      String duration;
      String attempts;
      String notes;
      if (item == null) {
        verdict = "—";
        duration = "—";
        attempts = "0";
        notes = "not attempted (run stopped before this entry)";
      } else {
        verdict = item.verdict() == null ? item.state().name() : item.verdict().label();
        long attemptCount = intents.stream().filter(r -> r.slug().equals(e.slug())).count();
        attempts =
            String.valueOf(
                Math.max(
                    attemptCount, item.state() == com.leetmd.core.model.RunState.SKIPPED ? 0 : 1));
        long dur =
            results.stream()
                .filter(r -> r.slug().equals(e.slug()))
                .mapToLong(r -> r.durationMs() == null ? 0 : r.durationMs())
                .sum();
        duration = dur > 0 ? dur + " ms" : "—";
        notes = item.note() == null ? "" : item.note().replace("|", "\\|");
      }
      md.append("| ")
          .append(e.index() + 1)
          .append(" | ")
          .append(escape(e.title()))
          .append(" | ")
          .append(escape(e.slug() == null ? "—" : e.slug()))
          .append(" | ")
          .append(escape(e.leetCodeLabel() == null ? "—" : e.leetCodeLabel()))
          .append(" | ")
          .append(escape(verdict))
          .append(" | ")
          .append(duration)
          .append(" | ")
          .append(attempts)
          .append(" | ")
          .append(escape(notes))
          .append(" |\n");
    }

    List<RunSummary.Item> skippedItems =
        summary.items().stream()
            .filter(i -> i.state() == com.leetmd.core.model.RunState.SKIPPED)
            .toList();
    md.append("\n## Skipped\n\n");
    if (skippedItems.isEmpty()) {
      md.append("_None._\n");
    } else {
      for (RunSummary.Item i : skippedItems) {
        md.append("- `")
            .append(i.slug())
            .append("` — ")
            .append(i.note() == null ? i.state().name() : i.note())
            .append('\n');
      }
    }

    md.append("\n## Interrupted / needs attention\n\n");
    List<RunSummary.Item> interruptedItems =
        summary.items().stream()
            .filter(i -> i.state() == com.leetmd.core.model.RunState.INTERRUPTED)
            .toList();
    boolean any = false;
    for (RunSummary.Item i : interruptedItems) {
      any = true;
      md.append("- `")
          .append(i.slug())
          .append("` — ")
          .append(i.note() == null ? "interrupted" : i.note())
          .append(" — resolve from the startup recovery prompt (never auto-resubmitted)\n");
    }
    if (journal != null) {
      for (SubmissionJournal.JournalRecord d : journal.scan().danglingIntents()) {
        if (summary.runId().equals(d.runId())) {
          any = true;
          md.append("- `")
              .append(d.slug())
              .append("` — journal intent from run ")
              .append(d.runId())
              .append(" has no RESULT (attempt ")
              .append(d.attempt())
              .append(")\n");
        }
      }
    }
    if (!any) {
      md.append("_None._\n");
    }

    md.append("\n## Diagnostics\n\n");
    List<Diagnostic> diags = manifest.diagnostics();
    if (diags.isEmpty()) {
      md.append("_None._\n");
    } else {
      for (Diagnostic d : diags) {
        md.append("- ").append(d.formatted()).append('\n');
      }
    }

    md.append("\n---\n_LeetMd is an unofficial, local-first helper. No official LeetCode ")
        .append("affiliation; see docs/DEPLOYMENT.md for limitations._\n");
    return md.toString();
  }

  /** Writes {@code leetmd-report-<runId>.md} into {@code reportDir} and returns the path. */
  public static Path write(
      Manifest manifest,
      RunSummary summary,
      RunConfig config,
      SubmissionJournal journal,
      Path reportDir)
      throws IOException {
    String content = render(manifest, summary, config, journal);
    Files.createDirectories(reportDir);
    Path out = reportDir.resolve("leetmd-report-" + sanitize(summary.runId()) + ".md");
    Files.writeString(out, content, StandardCharsets.UTF_8);
    return out;
  }

  private static String sanitize(String runId) {
    return runId.replaceAll("[^A-Za-z0-9._-]", "_");
  }

  private static String escape(String cell) {
    if (cell == null) {
      return "";
    }
    return cell.replace("|", "\\|").replace("\n", " ");
  }
}
