package com.leetmd.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leetmd.core.model.Manifest;
import com.leetmd.core.model.ProblemEntry;
import com.leetmd.support.Pipeline;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Manifest JSON round-trip for debug dumps (TASKS P3-4): serialization must be lossless and
 * ordering deterministic (document order).
 */
class ManifestRoundTripTest {

  @Test
  void manifestSurvivesJsonRoundTripLosslessly() throws Exception {
    Manifest original = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/kata-10.md"));

    byte[] json = JsonCodec.writePretty(original);
    Manifest back = JsonCodec.read(json, Manifest.class);

    assertEquals(original.sourceFile(), back.sourceFile());
    assertEquals(original.createdAt(), back.createdAt());
    assertEquals(original.entries(), back.entries(), "records compare structurally");
    assertEquals(original.diagnostics(), back.diagnostics());
    assertEquals(original.okCount(), back.okCount());
  }

  @Test
  void entryOrderIsDocumentOrder() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/kata-10.md"));
    List<String> titles = m.entries().stream().map(ProblemEntry::title).toList();
    assertEquals("Two Sum", titles.get(0));
    assertEquals("Valid Parentheses", titles.get(1));
    assertEquals("Fizz Buzz", titles.get(9));
    for (int i = 0; i < m.entries().size(); i++) {
      assertEquals(i, m.entries().get(i).index(), "indexes are dense and ordered");
    }
  }

  @Test
  void compactLineIsSingleLineForJournalUse() throws Exception {
    Manifest m = Pipeline.processFile(Path.of("src/test/resources/fixtures/md/derived-slug.md"));
    byte[] line = JsonCodec.writeCompactLine(m);
    String text = new String(line, java.nio.charset.StandardCharsets.UTF_8);
    assertTrue(text.endsWith("\n"));
    assertEquals(1, text.lines().count(), "one JSON object per line");
  }
}
