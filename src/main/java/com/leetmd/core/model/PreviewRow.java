package com.leetmd.core.model;

import java.util.List;

/**
 * One preview row: everything the UI table needs without touching Swing (FR-04, TASKS P3-5). Built
 * from a {@link Manifest}; pure data.
 */
public record PreviewRow(
    int index,
    String title,
    String slug,
    String slugNote,
    String languageLabel,
    int codeLength,
    String codeHashPrefix,
    String status,
    boolean submittable,
    List<String> diagnostics) {

  /** Builds rows for a manifest (stable document order). */
  public static List<PreviewRow> rowsFrom(Manifest manifest) {
    return rowsFrom(manifest, java.util.Map.of());
  }

  /**
   * Builds rows with pre-run dedupe decisions overlaid (TASKS P8-3): an entry that will be skipped
   * as already-accepted shows that in the status column BEFORE the confirmation gate.
   *
   * @param plannedSkips entry index → reason (from {@code DedupePlanner.planSkips})
   */
  public static List<PreviewRow> rowsFrom(
      Manifest manifest, java.util.Map<Integer, String> plannedSkips) {
    return manifest.entries().stream()
        .map(
            e ->
                new PreviewRow(
                    e.index(),
                    e.title(),
                    e.slug() == null ? "—" : e.slug(),
                    e.slug() == null
                        ? "unresolved"
                        : (e.slugDerived() ? "derived — verify" : "from URL"),
                    e.leetCodeLabel() == null ? "—" : e.leetCodeLabel(),
                    e.code() == null ? 0 : e.code().length(),
                    e.codeSha256() == null || e.codeSha256().length() < 8
                        ? (e.codeSha256() == null ? "—" : e.codeSha256())
                        : e.codeSha256().substring(0, 8),
                    plannedSkips.getOrDefault(e.index(), statusText(e)),
                    e.submittable(),
                    manifest.diagnosticsFor(e.index()).stream()
                        .map(Diagnostic::formatted)
                        .toList()))
        .toList();
  }

  private static String statusText(ProblemEntry e) {
    return switch (e.status()) {
      case OK -> "Ready";
      case INVALID -> "Invalid — fix the file";
      case SKIPPED_DUPLICATE -> "Skipped (duplicate)";
    };
  }
}
