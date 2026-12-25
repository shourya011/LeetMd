package com.leetmd.core.model;

import java.util.List;

/**
 * Raw parser output for one H1 section: extracted structure without semantic resolution. Semantic
 * rules (language/slug resolution, dedupe) run in the validator (ARCHITECTURE.md §5).
 *
 * @param index 0-based problem index within the document
 * @param title H1 heading text (display-only)
 * @param titleLine 1-based line of the H1
 * @param metadata metadata lines in order (before the first code fence)
 * @param fences all fenced code blocks in section order
 */
public record ParsedProblem(
    int index, String title, int titleLine, List<MetaLine> metadata, List<Fence> fences) {

  /**
   * One {@code Key: value} metadata line.
   *
   * @param rawKey key exactly as written (original casing)
   * @param canonicalKey lowercased, spaces/hyphens normalized (e.g. {@code problem-url}); {@code
   *     null} for unknown keys
   * @param value value after the first colon (may contain colons)
   * @param line 1-based line number
   */
  public record MetaLine(String rawKey, String canonicalKey, String value, int line) {}

  /**
   * One fenced code block.
   *
   * @param info raw info string (first word = language alias), {@code ""} when absent
   * @param code code content, fence indentation stripped (CommonMark semantics)
   * @param line 1-based line of the opening fence
   */
  public record Fence(String info, String code, int line) {}

  /** First fence is the solution; the rest are ignored with a warning (spec §8.2 rule 4). */
  public Fence solution() {
    return fences.isEmpty() ? null : fences.get(0);
  }
}
