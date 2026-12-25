package com.leetmd.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.support.Pipeline;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Preview view-model tests (TASKS P3-5) — no Swing involved by construction. */
class PreviewRowTest {

  @Test
  void rowsReflectManifestState() throws Exception {
    Manifest m =
        Pipeline.processFile(java.nio.file.Path.of("src/test/resources/fixtures/md/duplicates.md"));
    List<PreviewRow> rows = PreviewRow.rowsFrom(m);
    assertEquals(3, rows.size());

    PreviewRow first = rows.get(0);
    assertEquals("Two Sum", first.title());
    assertEquals("two-sum", first.slug());
    assertEquals("from URL", first.slugNote());
    assertEquals("Java", first.languageLabel());
    assertTrue(first.submittable());
    assertEquals("Ready", first.status());
    assertTrue(first.codeLength() > 0);
    assertEquals(8, first.codeHashPrefix().length());

    PreviewRow dup = rows.get(1);
    assertEquals("Skipped (duplicate)", dup.status());
    assertFalse(dup.submittable());
    assertTrue(
        dup.diagnostics().stream().anyMatch(s -> s.contains("W_DUPLICATE_PROBLEM")),
        dup.diagnostics()::toString);
  }

  @Test
  void derivedSlugIsFlaggedForVerification() throws Exception {
    Manifest m =
        Pipeline.processFile(
            java.nio.file.Path.of("src/test/resources/fixtures/md/derived-slug.md"));
    PreviewRow row = PreviewRow.rowsFrom(m).get(0);
    assertEquals("powx-n", row.slug());
    assertEquals("derived — verify", row.slugNote());
    assertTrue(row.submittable(), "derived slug is a warning, row stays ready");
  }

  @Test
  void invalidRowCarriesFormattedDiagnostics() throws Exception {
    Manifest m =
        Pipeline.processFile(
            java.nio.file.Path.of("src/test/resources/fixtures/md/unsupported-language.md"));
    PreviewRow row = PreviewRow.rowsFrom(m).get(0);
    assertFalse(row.submittable());
    assertEquals("Invalid — fix the file", row.status());
    assertTrue(row.diagnostics().stream().anyMatch(s -> s.contains("E_UNSUPPORTED_LANGUAGE")));
    assertEquals("from URL", row.slugNote(), "slug still resolves; the error is the language");
  }
}
