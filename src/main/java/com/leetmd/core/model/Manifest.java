package com.leetmd.core.model;

import java.time.Instant;
import java.util.List;

/**
 * The validated run plan shown in the preview: entries plus every diagnostic from parsing and
 * validation (ARCHITECTURE.md §5, FR-04).
 */
public record Manifest(
    String sourceFile,
    Instant createdAt,
    List<ProblemEntry> entries,
    List<Diagnostic> diagnostics) {

  public long okCount() {
    return entries.stream().filter(ProblemEntry::submittable).count();
  }

  public long invalidCount() {
    return entries.stream().filter(e -> e.status() == ProblemEntry.EntryStatus.INVALID).count();
  }

  public long skippedCount() {
    return entries.stream()
        .filter(e -> e.status() == ProblemEntry.EntryStatus.SKIPPED_DUPLICATE)
        .count();
  }

  public boolean hasErrors() {
    return diagnostics.stream().anyMatch(Diagnostic::isError);
  }

  /** Diagnostics belonging to one entry (for the preview row). */
  public List<Diagnostic> diagnosticsFor(int index) {
    return diagnostics.stream().filter(d -> d.sectionIndex() == index).toList();
  }

  /** File-level diagnostics (sectionIndex == {@link Diagnostic#FILE_LEVEL}). */
  public List<Diagnostic> fileDiagnostics() {
    return diagnostics.stream().filter(d -> d.sectionIndex() == Diagnostic.FILE_LEVEL).toList();
  }
}
