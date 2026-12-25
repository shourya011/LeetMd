package com.leetmd.core.model;

import com.leetmd.core.parse.SlugResolver;
import java.util.Map;

/**
 * One fully validated problem ready for preview and submission (ARCHITECTURE.md §5). Immutable;
 * diagnostics live in the {@link Manifest} (keyed by {@code index}).
 *
 * @param index 0-based position in the source document
 * @param slug LeetCode title slug used for navigation
 * @param slugSource whether the slug came from the URL or was derived from the title
 * @param language canonical language id (e.g. {@code python3})
 * @param leetCodeLabel label to pick in LeetCode's language dropdown
 * @param codeSha256 identity of the code for dedupe (never store secrets here)
 * @param status OK / INVALID / SKIPPED_DUPLICATE
 */
public record ProblemEntry(
    int index,
    String title,
    String slug,
    SlugResolver.Source slugSource,
    String url,
    String language,
    String leetCodeLabel,
    String code,
    String codeSha256,
    String difficulty,
    String tags,
    String notes,
    Map<String, String> extraMetadata,
    EntryStatus status) {

  /** Lifecycle status decided by validation (orchestrator may add skip states later). */
  public enum EntryStatus {
    OK,
    INVALID,
    SKIPPED_DUPLICATE
  }

  public boolean submittable() {
    return status == EntryStatus.OK;
  }

  public boolean slugDerived() {
    return slugSource == SlugResolver.Source.DERIVED;
  }
}
