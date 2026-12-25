package com.leetmd.core.validate;

import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.parse.MarkdownParser.ParseResult;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Assembles the final {@link Manifest}: parser diagnostics + validator diagnostics + entries. */
public final class ManifestBuilder {

  private ManifestBuilder() {}

  public static Manifest build(Path sourceFile, ParseResult parsed, Validator.Result validated) {
    List<Diagnostic> all = new ArrayList<>(parsed.diagnostics());
    all.addAll(validated.diagnostics());
    return new Manifest(
        sourceFile.toString(), Instant.now(), validated.entries(), List.copyOf(all));
  }

  /** Convenience for tests and one-shot parsing (no separate source file concept). */
  public static Manifest build(String sourceLabel, ParseResult parsed, Validator.Result validated) {
    return build(Path.of(sourceLabel), parsed, validated);
  }
}
