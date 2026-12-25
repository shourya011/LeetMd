package com.leetmd.support;

import com.leetmd.core.model.Diagnostic;
import com.leetmd.core.model.Manifest;
import com.leetmd.core.parse.MarkdownParser;
import com.leetmd.core.validate.ManifestBuilder;
import com.leetmd.core.validate.Validator;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Test helper: full parse → validate → manifest pipeline (mirrors production flow). */
public final class Pipeline {

  private Pipeline() {}

  public static Manifest process(String markdown) {
    MarkdownParser parser = new MarkdownParser();
    var parsed = parser.parse(markdown);
    Validator.Result validated = new Validator().validate(parsed);
    return ManifestBuilder.build("test.md", parsed, validated);
  }

  public static Manifest processFile(Path file) throws IOException {
    MarkdownParser parser = new MarkdownParser();
    var parsed = parser.parseFile(file);
    Validator.Result validated = new Validator().validate(parsed);
    return ManifestBuilder.build(file, parsed, validated);
  }

  public static Set<String> codes(List<Diagnostic> diagnostics) {
    return diagnostics.stream().map(Diagnostic::code).collect(Collectors.toSet());
  }

  public static Set<String> codes(Manifest manifest) {
    return codes(manifest.diagnostics());
  }

  public static boolean hasCode(Manifest manifest, String code) {
    return manifest.diagnostics().stream().anyMatch(d -> code.equals(d.code()));
  }
}
