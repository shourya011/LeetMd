package com.leetmd.ui;

import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.PreviewRow;
import com.leetmd.core.parse.MarkdownParser;
import com.leetmd.core.parse.MarkdownParser.ParseResult;
import com.leetmd.core.validate.ManifestBuilder;
import com.leetmd.core.validate.Validator;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * File pick → preview view model (TASKS P9-1): runs the parse → validate → manifest pipeline and
 * flattens everything the preview screen needs into one immutable result. Pure logic — no Swing —
 * so the enable-rule for Start ("at least one valid entry") is unit-testable headless.
 */
public final class LoadPreview {

  private LoadPreview() {}

  /**
   * One file's worth of preview state. {@code manifest == null} means the file could not be read.
   */
  public record Result(
      Path sourceFile, Manifest manifest, List<PreviewRow> rows, List<String> errors) {

    /** Entries that would actually run (status OK + submittable). */
    public long validCount() {
      return manifest == null ? 0 : manifest.okCount();
    }

    /** Start is enabled only when at least one entry is valid (P9-1 acceptance). */
    public boolean canStart() {
      return validCount() > 0;
    }

    public boolean loaded() {
      return manifest != null;
    }

    /** One-line summary for the preview header, e.g. {@code "3 ready · 1 invalid · 1 skipped"}. */
    public String summary() {
      if (manifest == null) {
        return "File could not be read";
      }
      return manifest.okCount()
          + " ready · "
          + manifest.invalidCount()
          + " invalid · "
          + manifest.skippedCount()
          + " skipped";
    }
  }

  /**
   * Parses and validates the file; never throws — problems come back as {@link Result#errors()}.
   */
  public static Result load(Path mdFile) {
    try {
      ParseResult parsed = new MarkdownParser().parseFile(mdFile);
      Validator.Result validated = new Validator().validate(parsed);
      Manifest manifest = ManifestBuilder.build(mdFile, parsed, validated);
      List<String> errors = new ArrayList<>();
      for (Diagnostic d : manifest.diagnostics()) {
        if (d.isError()) {
          errors.add(d.formatted());
        }
      }
      return new Result(mdFile, manifest, PreviewRow.rowsFrom(manifest), List.copyOf(errors));
    } catch (IOException e) {
      String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
      return new Result(mdFile, null, List.of(), List.of("Could not read file: " + message));
    }
  }
}
